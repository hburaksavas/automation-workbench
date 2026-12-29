package dev.testtr.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import dev.testtr.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** Verdict on a change from its impact report and fresh test results. Field names and values match change_flow.py. */
record ChangeReport(Path registry, Path requirements, Path sources, String baseRevision) {
    private static final Pattern REQUIREMENT = Pattern.compile("^\\s*Gereksinim: (\"(?:\\\\.|[^\"\\\\])*\")\\.", Pattern.MULTILINE);

    static ChangeReport of(ProjectService projects, Path module, JsonNode args, String base) throws Exception {
        Path registry = input(projects, module, args, "registry", "src/test/registry");
        if (!args.has("registry") && !Files.exists(registry)) registry = registry.resolveSibling("registry.json");
        return new ChangeReport(registry, input(projects, module, args, "requirements", "src/test/requirements.json"),
                input(projects, module, args, "sourceDirectory", "src/test/testtr"), forkPoint(module, base));
    }
    private static Path input(ProjectService projects, Path module, JsonNode args, String name, String standard) throws Exception {
        return projects.path(args.has(name) ? args.path(name).asText() : module.resolve(standard).toString());
    }
    /** The common ancestor, so newer commits on the base branch are not seen as this change. */
    private static String forkPoint(Path module, String base) throws Exception {
        Process git = new ProcessBuilder("git", "-C", module.toString(), "merge-base", base, "HEAD")
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        String revision = new String(git.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        if (git.waitFor() != 0) throw new IllegalArgumentException("The base revision is unknown or shares no history with HEAD; a shallow checkout must fetch it first");
        return revision;
    }

    /** results holds the impact report, if one was written, and only the test reports of this job. */
    ObjectNode evaluate(JsonNode results, boolean timedOut, boolean mavenFailed) throws Exception {
        JsonNode impact = results.path("impact");
        var report = ProjectService.JSON.createObjectNode().put("schemaVersion", 1);
        var reasons = new LinkedHashSet<String>();
        if (timedOut) reasons.add("timeout");
        else if (mavenFailed) reasons.add("build-or-test-failure");
        var scenarios = ProjectService.JSON.createArrayNode();
        for (JsonNode selected : impact.path("selected")) {
            var row = scenarios.addObject();
            for (String key : List.of("scenarioId", "source", "name", "reasons")) row.set(key, selected.path(key));
            outcome(row, results.path("suites"));
            if (!timedOut && !row.path("outcome").asText().equals("passed")) reasons.add("build-or-test-failure");
        }
        if (impact.path("mode").asText().equals("all") && scenarios.isEmpty()) reasons.add("no-scenario");
        var gaps = ProjectService.JSON.createArrayNode();
        var open = List.<RequirementCatalog.Requirement>of();
        if (!impact.path("coverageGaps").isEmpty()) {
            reasons.add("coverage-gap");
            open = openRequirements();
            JsonNode pages = ObjectRegistry.load(registry).snapshot();
            for (JsonNode gap : impact.path("coverageGaps")) gaps.add(((ObjectNode) gap.deepCopy()).put("nextStep",
                    !gap.path("page").isTextual() ? "add-registry-page"
                    : pages.path(gap.path("page").asText()).path("objects").isEmpty() ? "add-registry-objects"
                    : open.isEmpty() ? "add-requirement" : "draft-ready"));
        }
        report.put("status", reasons.isEmpty() ? "verified" : "review").set("reasons", ProjectService.JSON.valueToTree(reasons));
        report.put("baseRevision", baseRevision).set("selection", impact.path("mode").isTextual() ? impact.path("mode") : NullNode.instance);
        for (String key : List.of("changedFiles", "fallbackReasons"))
            report.set(key, impact.path(key).isArray() ? impact.path(key) : ProjectService.JSON.createArrayNode());
        report.set("scenarios", scenarios);
        report.set("coverageGaps", gaps);
        var requirementRows = report.putArray("requirementsWithoutScenario");
        for (var requirement : open) requirementRows.addObject().put("id", requirement.id())
                .put("version", requirement.version()).put("text", requirement.text());
        return report;
    }

    private static void outcome(ObjectNode row, JsonNode suites) {
        var cases = new ArrayList<JsonNode>();
        for (JsonNode suite : suites) for (JsonNode test : suite.path("testcases")) {
            String name = test.path("className").asText();
            if (name.substring(name.lastIndexOf('.') + 1).equals(row.path("scenarioId").asText())) cases.add(test);
        }
        if (cases.size() != 1) { row.put("outcome", "not-run"); return; }
        JsonNode test = cases.get(0);
        if (test.path("status").asText().equals("passed")) {
            row.put("outcome", test.path("retryFailures").isEmpty() ? "passed" : "unstable");
            return;
        }
        row.put("outcome", "failed");
        if (test.has("location")) row.set("location", test.path("location"));
        String code = test.at("/analysis/evidenceCodes/0").asText();
        if (!Set.of("", "NO_FAILURE", "NO_TYPED_EVIDENCE").contains(code)) row.put("evidenceCode", code);
    }

    /** Approved requirements that no scenario refers to. */
    private List<RequirementCatalog.Requirement> openRequirements() throws Exception {
        if (!Files.exists(requirements)) return List.of();
        var linked = new HashSet<String>();
        if (Files.isDirectory(sources)) try (var files = Files.walk(sources)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".testtr")).toList()) {
                var names = REQUIREMENT.matcher(Files.readString(file));
                while (names.find()) linked.add(ProjectService.JSON.readTree(names.group(1)).asText());
            }
        }
        return RequirementCatalog.load(requirements).approved().stream().filter(r -> !linked.contains(r.id())).toList();
    }
}
