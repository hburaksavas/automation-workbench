package dev.testtr.discovery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.IntNode;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Opt-in policy selection; source registries and proposals remain immutable. */
final class LocatorPolicy {
    static ObjectNode apply(Path proposalFile, Path registryFile, Path policyFile, Path output) throws Exception {
        OutputPaths.protect(output, List.of(proposalFile, registryFile, policyFile));
        JsonNode policy = JsonFiles.read(policyFile), proposal = JsonFiles.read(proposalFile);
        if (!policy.path("schemaVersion").equals(IntNode.valueOf(1)) || !policy.path("enabled").isBoolean()
                || !policy.path("allowedObjects").isObject()
                || !policy.path("maxChanges").canConvertToInt() || !policy.path("maxChanges").isIntegralNumber()
                || policy.path("maxChanges").asInt() < 1
                || !policy.path("maxValidationAgeSeconds").isIntegralNumber()
                || !policy.path("maxValidationAgeSeconds").canConvertToInt()
                || policy.path("maxValidationAgeSeconds").asInt() < 1)
            throw new IllegalArgumentException("Invalid locator policy version 1");
        var fields = policy.path("allowedObjects").fields();
        while (fields.hasNext()) {
            var field = fields.next();
            if (field.getKey().isBlank() || !field.getValue().isArray()) throw new IllegalArgumentException("Invalid allowedObjects");
            for (JsonNode name : field.getValue()) if (!name.isTextual() || name.asText().isBlank()) throw new IllegalArgumentException("Invalid allowed object name");
        }
        if (!proposal.path("schemaVersion").equals(IntNode.valueOf(1)) || !proposal.path("candidates").isArray())
            throw new IllegalArgumentException("Expected Discovery proposal version 1");
        JsonNode registry = RegistryStore.load(registryFile);
        if (!JsonFiles.hash(registry).equals(proposal.path("registryHash").asText()))
            throw new IllegalArgumentException("Registry changed; regenerate the proposal");
        var report = JsonFiles.JSON.createObjectNode().put("schemaVersion", 1)
                .put("proposalHash", JsonFiles.hash(proposal)).put("policyHash", JsonFiles.hash(policy))
                .put("registryHash", JsonFiles.hash(registry));
        var decisions = report.putArray("decisions");
        Set<String> selected = new LinkedHashSet<>(), ids = new HashSet<>(), targets = new HashSet<>();
        Instant now = Instant.now();
        for (JsonNode c : proposal.path("candidates")) {
            String id = JsonFiles.required(c, "id");
            if (!ids.add(id)) throw new IllegalArgumentException("Duplicate candidate: " + id);
            String target = c.path("pageName").asText() + "\n" + c.path("name").asText();
            if (!targets.add(target)) throw new IllegalArgumentException("Duplicate Registry target: " + target);
            String reason = reason(c, policy, registry, now);
            if (reason == null) selected.add(id);
            decisions.addObject().put("id", id).put("decision", reason == null ? "selected" : "review")
                    .put("reason", reason == null ? "policy-allowed" : reason);
        }
        if (selected.size() > policy.path("maxChanges").asInt()) {
            selected.clear();
            for (JsonNode decision : decisions) if ("selected".equals(decision.path("decision").asText()))
                ((ObjectNode)decision).put("decision", "review").put("reason", "change-limit-exceeded");
        }
        report.put("selectedCount", selected.size()).put("applied", false);
        if (!selected.isEmpty()) {
            new RegistrySuggestions().apply(proposalFile, registryFile, selected, output);
            report.put("applied", true).put("snapshot", output.toAbsolutePath().normalize().toString());
        }
        return report;
    }

    private static String reason(JsonNode c, JsonNode policy, JsonNode registry, Instant now) {
        if (!policy.path("enabled").asBoolean()) return "policy-disabled";
        boolean allowed = false;
        for (JsonNode name : policy.path("allowedObjects").path(c.path("pageName").asText()))
            allowed |= name.asText().equals(c.path("name").asText());
        if (!allowed) return "object-not-allowed";
        if (!"locator-change".equals(c.path("status").asText()) || !"locator-change".equals(c.path("changeKind").asText())
                || !c.path("reasons").isArray() || !c.path("reasons").isEmpty()) return "requires-review";
        JsonNode page = registry.path("pages").path(c.path("pageName").asText());
        if (!page.path("url").equals(c.path("pageUrl"))) return "page-mismatch";
        JsonNode before = page.path("objects").path(c.path("name").asText());
        if (!before.isObject() || !before.equals(c.path("before"))) return "before-mismatch";
        JsonNode after = c.path("after");
        if (before.size() != 2 || !before.path("css").isTextual()
                || !after.isObject() || after.size() != 2 || !before.path("type").equals(after.path("type"))
                || !after.path("css").isTextual() || after.path("css").asText().isBlank()
                || before.path("css").equals(after.path("css"))) return "not-css-only-change";
        JsonNode evidence = c.path("validationEvidence");
        if (!"passed".equals(c.path("validation").asText()) || !evidence.isArray() || evidence.size() != 2) return "validation-required";
        Set<Integer> passes = new HashSet<>();
        for (JsonNode e : evidence) {
            if (!e.path("oldMatches").equals(IntNode.valueOf(0))) return "old-locator-not-proven-missing";
            if (!e.path("passed").isBoolean() || !e.path("passed").asBoolean() || !e.path("matches").equals(IntNode.valueOf(1))
                    || !e.path("pass").isInt() || !Set.of(1, 2).contains(e.path("pass").asInt())
                    || !passes.add(e.path("pass").asInt())) return "validation-required";
            try {
                Instant time = Instant.parse(JsonFiles.required(e, "time"));
                if (time.isAfter(now) || time.isBefore(now.minusSeconds(policy.path("maxValidationAgeSeconds").asInt()))) return "validation-expired";
            } catch (IllegalArgumentException | DateTimeException ex) { return "validation-time-invalid"; }
        }
        return null;
    }
}
