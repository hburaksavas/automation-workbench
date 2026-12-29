package dev.testtr.discovery;

import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class RegistryWorkflowTest {
    @TempDir Path temp;
    @Test void validatesPagesBehindLoginAfterTheFlowLandsElsewhere() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            // The guard and the redirect after login run in the page, as in a single-page application.
            String body = "<!doctype html><meta charset=utf-8>" + (path.equals("/login")
                    ? "<button id=enter onclick=\"sessionStorage.user=1;location.href='/home'\">Gir</button>"
                    : "<script>if(!sessionStorage.user)location.replace('/login')</script><button id=" + path.substring(1) + ">Kaydet</button>");
            byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            var document = JsonFiles.JSON.createObjectNode(); var pages = document.putObject("pages");
            var objects = JsonFiles.JSON.createObjectNode(); var list = objects.putArray("objects");
            for (String name : new String[]{"home", "form"}) {
                pages.putObject(name).put("url", base + "/" + name).putObject("objects");
                list.addObject().put("name", "Kaydet").put("css", "[id=\"" + name + "\"]").put("type", "button").put("quality", "attribute")
                        .put("matches", 1).put("mainFrame", true).put("url", base + "/" + name);
            }
            Path registry = temp.resolve("r.json"), report = temp.resolve("d.json"), proposal = temp.resolve("p.json"), flow = temp.resolve("f.json");
            JsonFiles.write(registry, document); JsonFiles.write(report, objects);
            Files.writeString(flow, "[{\"action\":\"click\",\"css\":\"#enter\"},{\"action\":\"waitFor\",\"css\":\"#home\"}]");
            Main.main(new String[]{"suggest-registry", "--discovery", report.toString(), "--registry", registry.toString(), "--output", proposal.toString()});
            Main.main(new String[]{"validate-registry", "--proposal", proposal.toString(), "--output", temp.resolve("without.json").toString()});
            for (JsonNode c : JsonFiles.read(temp.resolve("without.json")).path("candidates")) assertEquals("failed", c.path("validation").asText());
            Main.main(new String[]{"validate-registry", "--proposal", proposal.toString(), "--flow", flow.toString(), "--output", temp.resolve("with.json").toString()});
            JsonNode candidates = JsonFiles.read(temp.resolve("with.json")).path("candidates");
            assertEquals(2, candidates.size());
            for (JsonNode c : candidates) {
                assertEquals("passed", c.path("validation").asText(), c.toPrettyString());
                assertEquals(c.path("pageName").asText().equals("form"), c.path("validationEvidence").path(0).path("reopenedAfterFlow").asBoolean());
            }
        } finally { server.stop(0); }
    }
    @Test void cliDiscoversValidatesAndAppliesOnlyAcceptedCandidate() throws Exception {
        Path page = temp.resolve("page.html");
        Files.writeString(page,"<meta charset=utf-8><button id='save'>Kaydet</button><label for='no'>Müşteri No</label><input id='no'>");
        Path registry = temp.resolve("registry.json");
        var document = JsonFiles.JSON.createObjectNode(); var customer = document.putObject("pages").putObject("Müşteri");
        customer.put("url", page.toUri().toString()); customer.putObject("objects").putObject("Kaydet").put("type","button").put("css","#old");
        JsonFiles.write(registry, document); String original = Files.readString(registry);
        Path discovery = temp.resolve("discovery.json"), proposal = temp.resolve("proposal.json"), validated = temp.resolve("validated.json"), snapshot = temp.resolve("snapshot.json");
        Main.main(new String[]{"discover","--url",page.toUri().toString(),"--headless","true","--duration","1","--output",discovery.toString()});
        Main.main(new String[]{"suggest-registry","--discovery",discovery.toString(),"--registry",registry.toString(),"--output",proposal.toString()});
        Main.main(new String[]{"validate-registry","--proposal",proposal.toString(),"--output",validated.toString()});
        JsonNode report = JsonFiles.read(validated);
        String id = "";
        for (JsonNode c : report.path("candidates")) {
            assertEquals("passed", c.path("validation").asText(), c.toPrettyString());
            assertEquals(2, c.path("validationEvidence").size());
            if ("Kaydet".equals(c.path("name").asText())) id = c.path("id").asText();
        }
        assertFalse(id.isBlank());
        Main.main(new String[]{"apply-registry","--proposal",validated.toString(),"--registry",registry.toString(),"--accept",id,"--output",snapshot.toString()});
        JsonNode objects = JsonFiles.read(snapshot).path("pages").path("Müşteri").path("objects");
        assertTrue(objects.path("Kaydet").path("css").asText().contains("save")); assertFalse(objects.has("Müşteri No"));
        assertEquals(original, Files.readString(registry));
        Path policy = temp.resolve("policy.json"), automatic = temp.resolve("automatic.json");
        var rules = JsonFiles.JSON.createObjectNode().put("schemaVersion", 1).put("enabled", true)
                .put("maxChanges", 1).put("maxValidationAgeSeconds", 300);
        rules.putObject("allowedObjects").putArray("Müşteri").add("Kaydet");
        JsonFiles.write(policy, rules);
        Main.main(new String[]{"apply-locator-policy", "--proposal", validated.toString(), "--registry", registry.toString(),
                "--policy", policy.toString(), "--output", automatic.toString()});
        assertEquals(JsonFiles.read(snapshot), JsonFiles.read(automatic));
        assertEquals(original, Files.readString(registry));

        // A later UI change must invalidate prior observations when revalidated.
        Files.writeString(page,"<button id='save'>Başka işlem</button><input id='no'>");
        Main.main(new String[]{"validate-registry","--proposal",proposal.toString(),"--output",temp.resolve("failed.json").toString()});
        for (JsonNode c : JsonFiles.read(temp.resolve("failed.json")).path("candidates")) assertEquals("failed",c.path("validation").asText());
    }
}
