package dev.testtr.maven;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.testtr.ObjectRegistry;
import dev.testtr.ReactRegistry;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

/** Writes Registry candidates found in React source as a report that Discovery can turn into a proposal. */
@Mojo(name = "react-registry", threadSafe = true)
public class ReactRegistryMojo extends AbstractMojo {
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;
    @Parameter(property = "testtr.registry")
    private File registry;
    @Parameter(property = "testtr.impactConfig")
    private File impactConfig;
    @Parameter(property = "testtr.baseUrl")
    private String baseUrl;
    @Parameter(defaultValue = "${project.build.directory}/testtr-react-registry.json", property = "testtr.reactReport")
    private File report;

    @Override public void execute() throws MojoExecutionException {
        try {
            Path module = project.getBasedir().toPath().toRealPath();
            Path repository = Path.of(ImpactMojo.git(module, "rev-parse", "--show-toplevel").strip()).toRealPath();
            Path registryPath = registry == null ? module.resolve("src/test/registry") : registry.toPath();
            if (registry == null && !Files.exists(registryPath)) registryPath = registryPath.resolveSibling("registry.json");
            Path configPath = impactConfig == null ? module.resolve("src/test/impact.json") : impactConfig.toPath();
            if (!Files.isRegularFile(configPath)) throw new IOException("Etki eşleme dosyası bulunamadı: " + configPath);
            var json = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
            var result = new ReactRegistry().find(repository, ObjectRegistry.load(registryPath), json.readTree(configPath.toFile()), baseUrl);
            Path output = report.toPath().toAbsolutePath();
            Files.createDirectories(output.getParent());
            json.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), result);
            getLog().info(result.objects().size() + " Registry adayı bulundu, " + result.skipped().size() + " öğe atlandı: " + output);
            if (!result.pagesWithoutSource().isEmpty()) getLog().warn("React kaynağı bulunamayan sayfalar: " + result.pagesWithoutSource());
            if (!result.uncertainties().isEmpty()) getLog().warn("Okunamayan veya belirsiz kaynaklar var; rapordaki uncertainties alanına bakın.");
        } catch (Exception exception) {
            throw new MojoExecutionException("React Registry adayları: " + exception.getMessage(), exception);
        }
    }
}
