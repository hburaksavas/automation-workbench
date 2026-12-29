package dev.testtr.runtime;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RunDataTest {
    @TempDir Path directory;
    private RunData previous, data;
    @BeforeEach void open() { previous = RunData.current; RunData.current = data = new RunData(); }
    @AfterEach void restore() { RunData.current = previous; }

    @Test void parallelScenariosShareOnePreparation() throws Exception {
        var calls = new AtomicInteger();
        var pool = Executors.newFixedThreadPool(8);
        try {
            var results = new HashSet<String>();
            Callable<String> need = () -> RunData.require("\"user\"", "a.testtr:2", false, run -> run.runId() + calls.incrementAndGet(), run -> calls.addAndGet(100));
            for (var result : pool.invokeAll(Collections.nCopies(20, need))) results.add(result.get());
            assertEquals(1, results.size());
            assertEquals(1, calls.get());
        } finally { pool.shutdownNow(); }
        data.close(directory);
        assertEquals(101, calls.get());
        try (var files = Files.list(directory)) {
            assertTrue(Files.readString(files.findFirst().orElseThrow()).contains("\"scope\":\"run\",\"data\":\"user\",\"preparation\":\"passed\",\"cleanup\":\"passed\"}"));
        }
    }
    @Test void failedPreparationIsSharedAndSecretsStayOutOfCleanupFailures() {
        var calls = new AtomicInteger();
        for (int i = 0; i < 2; i++) assertThrows(IllegalStateException.class, () -> RunData.require("\"token\"", "a.testtr:3", true,
                run -> { calls.incrementAndGet(); throw new IllegalStateException("private"); }, run -> { throw new IllegalStateException("private-value"); }));
        assertEquals(1, calls.get());
        var failure = assertThrows(AssertionError.class, () -> data.close(directory));
        assertTrue(failure.getMessage().startsWith("a.testtr:3"));
        assertNull(failure.getCause());
    }
    @Test void scopeIsSharedByScenariosAndCanBeChosen() {
        assertEquals(new ScenarioContext().scopeId(), new ScenarioContext().scopeId());
        String before = System.getProperty("testtr.runScope");
        try {
            System.setProperty("testtr.runScope", "ci-7");
            assertEquals("ci-7", new ScenarioContext().scopeId());
            System.setProperty("testtr.runScope", "bad\"value");
            assertThrows(IllegalArgumentException.class, ScenarioContext::new);
        } finally {
            if (before == null) System.clearProperty("testtr.runScope"); else System.setProperty("testtr.runScope", before);
        }
    }
}
