package dev.testtr.discovery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class LocatorMetrics {
    private LocatorMetrics() {}

    private static Map<String, JsonNode> candidates(JsonNode proposal) {
        if (proposal.path("schemaVersion").asInt() != 1 || !proposal.path("candidates").isArray())
            throw new IllegalArgumentException("Expected Discovery proposal version 1");
        Map<String, JsonNode> result = new LinkedHashMap<>();
        for (JsonNode candidate : proposal.path("candidates")) {
            if (!"locator-change".equals(candidate.path("changeKind").asText())) continue;
            String id = JsonFiles.required(candidate, "id");
            if (result.put(id, candidate) != null) throw new IllegalArgumentException("Duplicate candidate: " + id);
        }
        return result;
    }

    static void createReview(Path proposalFile, Path output) throws Exception {
        JsonNode proposal = JsonFiles.read(proposalFile);
        var review = JsonFiles.JSON.createObjectNode().put("schemaVersion", 1);
        Path directory = output.toAbsolutePath().normalize().getParent();
        Path source = proposalFile.toAbsolutePath().normalize();
        review.put("proposal", directory.getRoot().equals(source.getRoot()) ? directory.relativize(source).toString() : source.toString());
        review.put("proposalHash", JsonFiles.hash(proposal));
        var entries = review.putObject("reviews");
        candidates(proposal).forEach((id, candidate) -> entries.putObject(id)
                .put("page", candidate.path("pageName").asText()).put("name", candidate.path("name").asText())
                .put("decision", "pending").put("assessment", "unknown"));
        Files.createDirectories(directory);
        Files.writeString(output, review.toPrettyString(), StandardOpenOption.CREATE_NEW);
    }

    static ObjectNode measure(List<Path> files) throws Exception {
        var report = JsonFiles.JSON.createObjectNode().put("schemaVersion", 1);
        var rows = report.putArray("candidates");
        Set<List<String>> batches = new HashSet<>();
        int accepted = 0, rejected = 0, incorrect = 0, correct = 0;
        for (Path file : files) {
            JsonNode review = JsonFiles.read(file);
            JsonNode entries = review.path("reviews");
            if (review.path("schemaVersion").asInt() != 1 || !entries.isObject())
                throw new IllegalArgumentException("Expected locator review version 1: " + file);
            JsonNode proposal = JsonFiles.read(file.toAbsolutePath().resolveSibling(JsonFiles.required(review, "proposal")));
            if (!JsonFiles.hash(proposal).equals(JsonFiles.required(review, "proposalHash")))
                throw new IllegalArgumentException("Reviewed proposal changed: " + file);
            String registry = JsonFiles.required(proposal, "registryHash");
            String generated = JsonFiles.required(proposal, "generatedAt");
            if (!batches.add(List.of(registry, generated)))
                throw new IllegalArgumentException("Multiple reviews for the same proposal generation: " + file);
            var candidates = candidates(proposal);
            if (entries.size() != candidates.size()) throw new IllegalArgumentException("Review candidate count differs: " + file);
            for (var entry : candidates.entrySet()) {
                String id = entry.getKey();
                JsonNode candidate = entry.getValue(), feedback = entries.path(id);
                String decision = JsonFiles.required(feedback, "decision");
                String assessment = JsonFiles.required(feedback, "assessment");
                switch (decision) {
                    case "accepted" -> accepted++;
                    case "rejected" -> rejected++;
                    case "pending" -> { }
                    default -> throw new IllegalArgumentException("Unknown decision for " + id);
                }
                switch (assessment) {
                    case "incorrect" -> incorrect++;
                    case "correct" -> correct++;
                    case "unknown" -> { }
                    default -> throw new IllegalArgumentException("Unknown assessment for " + id);
                }
                rows.addObject().put("generatedAt", generated).put("registryHash", registry).put("id", id)
                        .put("page", candidate.path("pageName").asText()).put("name", candidate.path("name").asText())
                        .put("status", candidate.path("status").asText()).put("validation", candidate.path("validation").asText())
                        .put("decision", decision).put("assessment", assessment);
            }
        }
        int decided = accepted + rejected, assessed = correct + incorrect;
        var summary = report.putObject("summary").put("proposalCount", batches.size()).put("candidateCount", rows.size())
                .put("accepted", accepted).put("rejected", rejected).put("pending", rows.size() - decided)
                .put("correct", correct).put("incorrect", incorrect).put("unknown", rows.size() - assessed);
        if (decided > 0) summary.put("acceptanceRate", (double) accepted / decided);
        else summary.putNull("acceptanceRate");
        if (assessed > 0) summary.put("incorrectRate", (double) incorrect / assessed);
        else summary.putNull("incorrectRate");
        return report;
    }
}
