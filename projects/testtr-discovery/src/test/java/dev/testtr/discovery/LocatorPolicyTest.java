package dev.testtr.discovery;

import com.fasterxml.jackson.databind.node.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class LocatorPolicyTest {
    @TempDir Path temp;
    @Test void policyGuardsAndImmutableSnapshot() throws Exception {
        Path registry = temp.resolve("registry.json"), proposalFile = temp.resolve("proposal.json"), policyFile = temp.resolve("policy.json"), output = temp.resolve("snapshot.json");
        ObjectNode source = JsonFiles.JSON.createObjectNode();
        var page = source.putObject("pages").putObject("Login"); page.put("url", "https://example.test/");
        var before = page.putObject("objects").putObject("Save").put("type", "button").put("css", "#old");
        JsonFiles.write(registry, source); String original = Files.readString(registry);
        var proposal = JsonFiles.JSON.createObjectNode().put("schemaVersion", 1).put("registryHash", JsonFiles.hash(source));
        var c = proposal.putArray("candidates").addObject().put("id", "a").put("pageName", "Login").put("name", "Save")
                .put("pageUrl", "https://example.test/").put("status", "locator-change").put("changeKind", "locator-change").put("validation", "passed");
        c.set("before", before.deepCopy()); c.putArray("reasons"); c.putObject("after").put("type", "button").put("css", "#new");
        var evidence = c.putArray("validationEvidence");
        for (int i=1;i<=2;i++) evidence.addObject().put("pass", i).put("passed", true).put("matches", 1).put("oldMatches", 0).put("time", Instant.now().toString());
        var policy = JsonFiles.JSON.createObjectNode().put("schemaVersion", 1).put("enabled", false).put("maxChanges", 1).put("maxValidationAgeSeconds", 300);
        policy.putObject("allowedObjects").putArray("Login").add("Save");
        JsonFiles.write(proposalFile, proposal); JsonFiles.write(policyFile, policy);
        assertFalse(LocatorPolicy.apply(proposalFile, registry, policyFile, output).path("applied").asBoolean());
        policy.put("enabled", true); JsonFiles.write(policyFile, policy);
        ((ObjectNode)evidence.get(0)).put("time", Instant.now().minusSeconds(600).toString()); JsonFiles.write(proposalFile, proposal);
        assertFalse(LocatorPolicy.apply(proposalFile, registry, policyFile, output).path("applied").asBoolean());
        ((ObjectNode)evidence.get(0)).put("time", Instant.now().toString()).put("pass", 2); JsonFiles.write(proposalFile, proposal);
        assertFalse(LocatorPolicy.apply(proposalFile, registry, policyFile, output).path("applied").asBoolean());
        ((ObjectNode)evidence.get(0)).put("pass", 1); JsonFiles.write(proposalFile, proposal);
        policy.putObject("allowedObjects"); JsonFiles.write(policyFile, policy);
        assertFalse(LocatorPolicy.apply(proposalFile, registry, policyFile, output).path("applied").asBoolean());
        policy.putObject("allowedObjects").putArray("Login").add("Save").add("Send"); JsonFiles.write(policyFile, policy);
        c.put("pageUrl", "https://other.test/"); JsonFiles.write(proposalFile, proposal);
        assertFalse(LocatorPolicy.apply(proposalFile, registry, policyFile, output).path("applied").asBoolean());
        c.put("pageUrl", "https://example.test/");
        ((ObjectNode)evidence.get(0)).put("matches", "1"); JsonFiles.write(proposalFile, proposal);
        assertFalse(LocatorPolicy.apply(proposalFile, registry, policyFile, output).path("applied").asBoolean());
        ((ObjectNode)evidence.get(0)).put("matches", 1);
        ((ObjectNode)evidence.get(1)).put("oldMatches", 1); JsonFiles.write(proposalFile, proposal);
        assertEquals("old-locator-not-proven-missing", LocatorPolicy.apply(proposalFile, registry, policyFile, output)
                .path("decisions").get(0).path("reason").asText());
        ((ObjectNode)evidence.get(1)).put("oldMatches", 0);
        var second = c.deepCopy().put("id", "b").put("name", "Send");
        ((ObjectNode)page.path("objects")).set("Send", before.deepCopy()); JsonFiles.write(registry, source);
        proposal.put("registryHash", JsonFiles.hash(source)); ((ArrayNode)proposal.path("candidates")).add(second); JsonFiles.write(proposalFile, proposal);
        assertEquals("change-limit-exceeded", LocatorPolicy.apply(proposalFile, registry, policyFile, output).path("decisions").get(0).path("reason").asText());
        second.put("id", "a"); JsonFiles.write(proposalFile, proposal);
        assertThrows(IllegalArgumentException.class, () -> LocatorPolicy.apply(proposalFile, registry, policyFile, output));
        ((ArrayNode)proposal.path("candidates")).remove(1); ((ObjectNode)page.path("objects")).remove("Send");
        JsonFiles.write(registry, source); proposal.put("registryHash", "stale"); JsonFiles.write(proposalFile, proposal);
        assertThrows(IllegalArgumentException.class, () -> LocatorPolicy.apply(proposalFile, registry, policyFile, output));
        proposal.put("registryHash", JsonFiles.hash(source)); JsonFiles.write(proposalFile, proposal);
        assertFalse(Files.exists(output));
        assertTrue(LocatorPolicy.apply(proposalFile, registry, policyFile, output).path("applied").asBoolean());
        assertEquals(original, Files.readString(registry));
        assertEquals("#new", JsonFiles.read(output).path("pages").path("Login").path("objects").path("Save").path("css").asText());
        assertThrows(FileAlreadyExistsException.class, () -> LocatorPolicy.apply(proposalFile, registry, policyFile, output));
    }
}
