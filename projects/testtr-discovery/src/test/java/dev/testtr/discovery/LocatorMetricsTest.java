package dev.testtr.discovery;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class LocatorMetricsTest {
    @TempDir Path root;

    private Path review(String generation) throws Exception {
        var proposal = JsonFiles.JSON.createObjectNode().put("schemaVersion", 1)
                .put("registryHash", "baseline").put("generatedAt", generation);
        var candidates = proposal.putArray("candidates");
        candidates.addObject().put("id", "save").put("changeKind", "locator-change").put("validation", "passed");
        candidates.addObject().put("id", "cancel").put("changeKind", "locator-change").put("status", "review");
        candidates.addObject().put("id", "new").put("changeKind", "new");
        var source = root.resolve(generation + ".json");
        JsonFiles.write(source, proposal);
        var review = root.resolve("reviews/" + generation + ".json");
        LocatorMetrics.createReview(source, review);
        return review;
    }

    @Test void separatesDecisionsFromCorrectnessAcrossGenerations() throws Exception {
        var first = review("first");
        var second = review("second");
        var review = JsonFiles.read(first);
        ((ObjectNode)review.at("/reviews/save")).put("decision", "accepted").put("assessment", "incorrect");
        ((ObjectNode)review.at("/reviews/cancel")).put("decision", "rejected");
        JsonFiles.write(first, review);
        var report = LocatorMetrics.measure(List.of(first, second));
        var summary = report.path("summary");
        assertEquals(4, report.path("candidates").size());
        assertEquals(2, summary.path("pending").asInt());
        assertEquals(3, summary.path("unknown").asInt());
        assertEquals(0.5, summary.path("acceptanceRate").doubleValue());
        assertEquals(1.0, summary.path("incorrectRate").doubleValue());
        var empty = LocatorMetrics.measure(List.of(second)).path("summary");
        assertTrue(empty.path("incorrectRate").isNull());
        assertTrue(empty.path("acceptanceRate").isNull());
    }

    @Test void rejectsDuplicateOrStaleReviewsAndPreservesExistingDecisions() throws Exception {
        var file = review("first");
        assertThrows(FileAlreadyExistsException.class, () -> LocatorMetrics.createReview(root.resolve("first.json"), file));
        assertThrows(IllegalArgumentException.class, () -> LocatorMetrics.measure(List.of(file, file)));
        var proposal = (ObjectNode)JsonFiles.read(root.resolve("first.json"));
        JsonFiles.write(root.resolve("first.json"), proposal.put("registryHash", "changed"));
        assertThrows(IllegalArgumentException.class, () -> LocatorMetrics.measure(List.of(file)));
    }

    @Test void refusesPartialOrUnrecognizedDecisions() throws Exception {
        var file = review("first");
        var review = JsonFiles.read(file);
        ((ObjectNode)review.at("/reviews/save")).put("decision", "maybe");
        JsonFiles.write(file, review);
        assertThrows(IllegalArgumentException.class, () -> LocatorMetrics.measure(List.of(file)));
        ((ObjectNode)review.path("reviews")).remove("save");
        JsonFiles.write(file, review);
        assertThrows(IllegalArgumentException.class, () -> LocatorMetrics.measure(List.of(file)));
    }
}
