package dev.testtr.mcp;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import dev.testtr.*;
import java.nio.file.*;
import java.util.*;

/** Framework-independent validation and preview; never writes generated sources. */
final class ProjectService {
    static final ObjectMapper JSON = new ObjectMapper();
    private final Path root;
    ProjectService(Path root) throws Exception { this.root = root.toRealPath(); }
    Path path(String value) throws Exception {
        Path candidate = root.resolve(value).normalize().toAbsolutePath();
        Path existing = candidate;
        while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) existing = existing.getParent();
        // Compare real paths so that 8.3 names and junctions of the root are not mistaken for outside paths.
        Path resolved = existing == null ? candidate : existing.toRealPath().resolve(existing.relativize(candidate)).normalize();
        if (!resolved.startsWith(root)) throw new IllegalArgumentException("Path is outside project root");
        return candidate.startsWith(root) ? candidate : resolved;
    }
    ObjectNode analyze(JsonNode args) throws Exception {
        var analyzer = new FailureAnalyzer();
        Path directory = path(args.path("reportsDirectory").asText());
        var reports = analyzer.reports(directory);
        for (Path report : reports) path(report.toString());
        var result = analyzer.analyze(reports);
        result.put("reportsDirectory", directory.toString());
        result.put("reportScope", "existing-reports; files may belong to different runs");
        return result;
    }
    /** Paths in the config are relative to the Git repository, as in Maven impact analysis. */
    ObjectNode reactCandidates(JsonNode args) throws Exception {
        Path config = path(args.path("config").asText()), registry = path(args.path("registry").asText());
        Path output = path(args.path("output").asText());
        if (!output.toString().endsWith(".json")) throw new IllegalArgumentException("output must be a .json file");
        // A new JSON file inside the Registry directory would become part of the Registry.
        if (output.startsWith(registry)) throw new IllegalArgumentException("output must be outside the Registry");
        if (!Files.isRegularFile(config)) throw new IllegalArgumentException("Config not found: " + config);
        Path repository = config.toRealPath().getParent();
        while (repository != null && !Files.exists(repository.resolve(".git"))) repository = repository.getParent();
        if (repository == null || !repository.startsWith(root)) throw new IllegalArgumentException("Git repository of the config must be inside project root");
        ReactRegistry.Report report;
        try {
            report = new ReactRegistry().find(repository, ObjectRegistry.load(registry), JSON.readTree(config.toFile()),
                    args.path("baseUrl").asText(null));
        } catch (java.io.IOException e) { throw new IllegalArgumentException(e.getMessage(), e); }
        ObjectNode result = JSON.valueToTree(report);
        Files.createDirectories(output.getParent());
        try { Files.writeString(output, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(result), StandardOpenOption.CREATE_NEW); }
        catch (FileAlreadyExistsException e) { throw new IllegalArgumentException("output already exists: " + output); }
        return result.put("output", output.toString());
    }
    ObjectNode compile(JsonNode args, boolean generate) throws Exception {
        Path source = path(args.path("source").asText()), registry = path(args.path("registry").asText());
        Path helpers = path(args.path("helpers").asText("src/test/helpers.json"));
        RequirementCatalog catalog = null;
        Path requirements = path(args.path("requirements").asText("src/test/requirements.json"));
        if (args.has("requirements") || Files.exists(requirements)) catalog = RequirementCatalog.load(requirements);
        // Imported files are resolved by the existing compiler. Root is a trusted project boundary,
        // not a sandbox for project code or its declared dependencies.
        var objects = ObjectRegistry.load(registry);
        var compiler = new ScenarioCompiler();
        var scenarios = compiler.parseAll(source, objects, helpers, catalog);
        var target = ScenarioCompiler.Target.valueOf(args.path("framework").asText("SELENIDE").toUpperCase(Locale.ROOT));
        var result = JSON.createObjectNode().put("valid", true).put("framework", target.name());
        var list = result.putArray("scenarios");
        String relative = args.path("relativeSource").asText(source.getFileName().toString());
        for (var scenario : scenarios) {
            String id = ScenarioIdentity.className(relative, scenario.name());
            var metadata = new LinkedHashMap<String,String>();
            metadata.put("registrySha256", objects.sha256()); metadata.put("framework", target.name());
            metadata.put("compilerVersion", "0.1.0-SNAPSHOT");
            if (catalog != null) metadata.putAll(catalog.metadata(scenario.requirement(), relative));
            String java = compiler.generate(scenario, relative, id, target, metadata);
            var item = list.addObject().put("scenarioId", id).put("name", scenario.name()).put("source", relative);
            if (generate) item.put("java", java);
        }
        return result;
    }
}
