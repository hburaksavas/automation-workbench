package dev.testtr.runtime;

import org.junit.jupiter.api.extension.*;

/** Ties run data to the JUnit execution: the root store is closed after its last test. */
public final class RunDataExtension implements BeforeEachCallback {
    @Override public void beforeEach(ExtensionContext context) {
        context.getRoot().getStore(ExtensionContext.Namespace.create(RunData.class)).getOrComputeIfAbsent(RunData.class, key -> {
            var data = new RunData();
            RunData.current = data;
            return (ExtensionContext.Store.CloseableResource) () -> data.close(java.nio.file.Path.of("target", "testtr-run"));
        });
    }
}
