package dev.testtr.runtime;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/** Data shared by the scenarios of one JUnit execution. RunDataExtension opens and closes it. */
public final class RunData {
    private record Prepared(String value, Throwable failure) {}
    static volatile RunData current;
    private final ScenarioContext context = ScenarioContext.forRunData();
    private final Map<String, Prepared> prepared = new HashMap<>();

    /** Prepares once, even with parallel scenarios. A failed preparation is not repeated; every scenario needing it fails. */
    public static String require(String jsonName, String location, boolean secret,
                                 Function<ScenarioContext, String> prepare, Consumer<ScenarioContext> cleanup) {
        RunData run = current;
        if (run == null) throw new IllegalStateException("Run data needs RunDataExtension");
        return run.get(jsonName, location, secret, prepare, cleanup);
    }

    private synchronized String get(String jsonName, String location, boolean secret,
                                    Function<ScenarioContext, String> prepare, Consumer<ScenarioContext> cleanup) {
        Prepared result = prepared.get(jsonName);
        if (result == null) {
            if (secret) context.markSensitive();
            context.requireData(jsonName, location, () -> cleanup.accept(context));
            try {
                result = new Prepared(prepare.apply(context), null);
                context.dataReady();
            } catch (RuntimeException | AssertionError failure) { result = new Prepared(null, failure); }
            prepared.put(jsonName, result);
        }
        // Printed by every scenario, so each JUnit report names the shared data it depends on.
        System.out.printf("TESTTR_DATA {\"runId\":\"%s\",\"scopeId\":\"%s\",\"scope\":\"run\",\"data\":%s,\"preparation\":\"%s\"}%n",
                context.runId(), context.scopeId(), jsonName, result.failure() == null ? "passed" : "failed");
        if (result.failure() instanceof RuntimeException failure) throw failure;
        if (result.failure() instanceof AssertionError failure) throw failure;
        return result.value();
    }

    /** No scenario owns this output, so the outcome is also kept in target/testtr-run. A cleanup failure fails the Maven run. */
    synchronized void close(Path directory) {
        Throwable failure = null;
        try { context.cleanupData(null); }
        catch (RuntimeException | AssertionError problem) { failure = problem; throw problem; }
        finally {
            try {
                if (!context.dataEvidence().isEmpty()) {
                    Files.createDirectories(directory);
                    Files.write(directory.resolve(context.runId() + ".jsonl"), context.dataEvidence());
                }
            } catch (IOException problem) {
                if (failure == null) throw new UncheckedIOException(problem);
                failure.addSuppressed(problem);
            }
        }
    }
}
