package dev.testtr.maven;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.testtr.ObjectRegistry;
import java.io.IOException;
import java.nio.file.Path;

final class LocatorTrial {
    private LocatorTrial() {}

    static ObjectRegistry prepare(ObjectRegistry baseline, Path proposal, String id) throws IOException {
        var json = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        JsonNode report = json.readTree(proposal.toFile());
        JsonNode pages = baseline.snapshot();
        if (report == null || report.path("schemaVersion").asInt() != 1 ||
                !ObjectRegistry.fromPages(pages).sha256().equals(report.path("registryHash").asText()))
            throw new IllegalArgumentException("Registry veya öneri sürümü değişti; öneriyi yeniden üretin.");
        JsonNode candidate = null;
        for (JsonNode item : report.path("candidates")) {
            if (!id.equals(item.path("id").asText())) continue;
            if (candidate != null) throw new IllegalArgumentException("Aday kimliği birden fazla kayıtta bulundu.");
            candidate = item;
        }
        if (candidate == null || !"locator-change".equals(candidate.path("status").asText()) ||
                !"passed".equals(candidate.path("validation").asText()))
            throw new IllegalArgumentException("Tarayıcıda doğrulanmış bir locator değişikliği seçin.");
        JsonNode evidence = candidate.path("validationEvidence");
        if (evidence.size() != 2 || !passed(evidence.path(0), 1) || !passed(evidence.path(1), 2))
            throw new IllegalArgumentException("İki bağımsız doğrulama kanıtı gerekli.");
        JsonNode page = pages.path(candidate.path("pageName").asText());
        JsonNode object = page.path("objects").path(candidate.path("name").asText());
        JsonNode after = candidate.path("after");
        if (!(object instanceof ObjectNode entry) || !object.equals(candidate.path("before")) ||
                !page.path("url").equals(candidate.path("pageUrl")) || !object.path("type").equals(after.path("type")) ||
                !after.path("css").isTextual() || after.path("css").asText().isBlank() ||
                object.path("css").equals(after.path("css")))
            throw new IllegalArgumentException("Öneri mevcut objenin locator değişikliğiyle eşleşmiyor.");
        entry.set("css", after.get("css"));
        return ObjectRegistry.fromPages(pages);
    }

    private static boolean passed(JsonNode record, int pass) {
        return record.path("pass").asInt() == pass && record.path("passed").asBoolean()
                && record.path("matches").asInt() == 1;
    }
}
