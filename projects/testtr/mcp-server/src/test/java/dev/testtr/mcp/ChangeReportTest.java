package dev.testtr.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ChangeReportTest {
    @TempDir Path root;
    private ChangeReport report;

    @BeforeEach void files() throws Exception {
        Files.createDirectories(root.resolve("testtr/alt"));
        Files.writeString(root.resolve("testtr/alt/a.testtr"), "Senaryo: \"A\".\n  Gereksinim: \"R-1\".\n");
        Files.writeString(root.resolve("registry.json"), "{\"pages\":{\"A\":{\"objects\":{\"Kaydet\":{}}},\"Boş\":{\"objects\":{}}}}");
        Files.writeString(root.resolve("requirements.json"), """
            {"schemaVersion":1,"requirements":[
            {"id":"R-1","version":"1","status":"approved","text":"Bağlı"},
            {"id":"R-2","version":"1","status":"approved","text":"Açık"},
            {"id":"R-3","version":"1","status":"draft","text":"Onaysız"}]}""");
        report = new ChangeReport(root.resolve("registry.json"), root.resolve("requirements.json"), root.resolve("testtr"), "base");
    }
    private JsonNode evaluate(String impact, String cases) throws Exception {
        return report.evaluate(ProjectService.JSON.readTree("{\"impact\":{" + impact + "},\"suites\":[{\"testcases\":[" + cases + "]}]}"), false, false);
    }
    private static final String SELECTED = "\"mode\":\"selected\",\"selected\":[{\"scenarioId\":\"X\",\"source\":\"a.testtr\",\"name\":\"A\",\"reasons\":[]}]";
    private static String test(String status, String rest) { return "{\"className\":\"dev.testtr.generated.X\",\"status\":\"" + status + "\"" + rest + "}"; }

    @Test void onlyOneCleanPassVerifiesAScenario() throws Exception {
        var passed = evaluate(SELECTED, test("passed", ""));
        assertEquals("verified", passed.path("status").asText());
        assertEquals("passed", passed.at("/scenarios/0/outcome").asText());
        String[][] others = {{"unstable", test("passed", ",\"retryFailures\":[{}]")}, {"failed", test("skipped", "")}, {"not-run", ""},
                {"not-run", test("passed", "") + "," + test("passed", "")}};
        for (String[] other : others) {
            var value = evaluate(SELECTED, other[1]);
            assertEquals(other[0], value.at("/scenarios/0/outcome").asText());
            assertEquals("[\"build-or-test-failure\"]", value.path("reasons").toString());
        }
        var failed = evaluate(SELECTED, test("failed", ",\"location\":\"a.testtr:3\",\"analysis\":{\"evidenceCodes\":[\"ASSERTION_MISMATCH\"]}"));
        assertEquals("a.testtr:3", failed.at("/scenarios/0/location").asText());
        assertEquals("ASSERTION_MISMATCH", failed.at("/scenarios/0/evidenceCode").asText());
    }
    @Test void gapsNameTheMissingInput() throws Exception {
        String gaps = "\"mode\":\"none\",\"coverageGaps\":[{\"page\":\"A\"},{\"page\":\"Boş\"},{\"page\":null,\"route\":\"/x\"}]";
        var value = evaluate(gaps, "");
        assertEquals("[\"coverage-gap\"]", value.path("reasons").toString());
        assertEquals(java.util.List.of("draft-ready", "add-registry-objects", "add-registry-page"), value.path("coverageGaps").findValuesAsText("nextStep"));
        assertEquals(java.util.List.of("R-2"), value.path("requirementsWithoutScenario").findValuesAsText("id"));
        Files.delete(root.resolve("requirements.json"));
        assertEquals("add-requirement", evaluate(gaps, "").at("/coverageGaps/0/nextStep").asText());
    }
    @Test void missingScenariosTimeoutsAndBuildFailuresNeedReview() throws Exception {
        assertEquals("[\"no-scenario\"]", evaluate("\"mode\":\"all\"", "").path("reasons").toString());
        var empty = ProjectService.JSON.createObjectNode();
        var late = report.evaluate(empty, true, false);
        assertEquals("[\"timeout\"]", late.path("reasons").toString());
        assertTrue(late.path("selection").isNull());
        assertEquals("review", report.evaluate(empty, false, true).path("status").asText());
    }
}
