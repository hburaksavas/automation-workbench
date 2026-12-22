package dev.testtr.discovery;

import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** A second spelling of a directory, like the 8.3 temp path on Windows CI runners. */
final class DirectoryAlias {
    static Path create(Path link, Path target) throws Exception {
        if (!System.getProperty("os.name").startsWith("Windows")) return Files.createSymbolicLink(link, target);
        // Junctions, unlike symbolic links, need no elevated rights.
        var process = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assertEquals(0, process.waitFor());
        return link;
    }
}
