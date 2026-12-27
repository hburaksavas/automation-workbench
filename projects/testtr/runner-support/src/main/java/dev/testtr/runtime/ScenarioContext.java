package dev.testtr.runtime;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** A fresh instance belongs to exactly one scenario, including its cleanup. */
public final class ScenarioContext {
    private record Value(String text, boolean secret) {}
    private final String runId = UUID.randomUUID().toString();
    private final Map<String, Value> values = new HashMap<>();
    private final Function<String, String> settings;
    private final Function<String, String> secrets;
    private static final class Data {
        final String name, location;
        final Runnable cleanup;
        boolean ready;
        Data(String name, String location, Runnable cleanup) { this.name = name; this.location = location; this.cleanup = cleanup; }
    }
    private final java.util.ArrayDeque<Data> data = new java.util.ArrayDeque<>();
    private boolean sensitive;
    private BrowserSession session;

    <T> T prepare(BrowserSession adapter, Class<T> pageType) {
        if (session != null) throw new IllegalStateException("Session already bound");
        session = java.util.Objects.requireNonNull(adapter);
        return pageType.cast(java.util.Objects.requireNonNull(adapter.prepare(this)));
    }

    public <T extends BrowserSession> T session(Class<T> type) {
        return type.cast(java.util.Objects.requireNonNull(session, "No scenario session"));
    }

    public ScenarioContext() {
        this(System::getProperty, System::getenv);
    }

    public ScenarioContext(Function<String, String> settings, Function<String, String> secrets) {
        this.settings = settings;
        this.secrets = secrets;
    }

    public String runId() { return runId; }
    public void reportCleanup(String status) {
        System.out.printf("TESTTR_RUN {\"runId\":\"%s\",\"cleanupStatus\":\"%s\"}%n", runId, status);
    }

    /** Registers cleanup before preparation starts, so partially created data is also cleaned. */
    public void requireData(String jsonName, String location, Runnable cleanup) {
        data.push(new Data(jsonName, location, cleanup));
    }

    public void dataReady() { data.element().ready = true; }

    /** Cleans in reverse order, attempts every entry and reports outcomes without data values. */
    public void cleanupData(Throwable earlier) {
        Throwable first = earlier;
        while (!data.isEmpty()) {
            Data item = data.pop();
            String status = "failed";
            try {
                item.cleanup.run();
                status = "passed";
            } catch (RuntimeException | AssertionError cause) {
                AssertionError failure = failure(item.location, cause);
                if (first == null) first = failure;
                else first.addSuppressed(failure);
            }
            System.out.printf("TESTTR_DATA {\"runId\":\"%s\",\"data\":%s,\"preparation\":\"%s\",\"cleanup\":\"%s\"}%n",
                    runId, item.name, item.ready ? "passed" : "failed", status);
        }
        if (first instanceof RuntimeException failure) throw failure;
        if (first instanceof AssertionError failure) throw failure;
    }

    public void markSensitive() { sensitive = true; }

    public void setting(String key, String variable) {
        put(variable, require(settings.apply(key), key), false);
    }

    public void secret(String key, String variable) {
        sensitive = true;
        put(variable, require(secrets.apply(key), key), true);
    }

    public void put(String name, String value, boolean secret) {
        if (secret) sensitive = true;
        values.put(name, new Value(require(value, name), secret));
    }

    public String value(String name) {
        Value value = values.get(name);
        if (value == null) throw new MissingTestValueException("Değişken henüz oluşturulmadı: " + name);
        return value.text();
    }

    public AssertionError failure(String location, Throwable cause) {
        FailureCode code = FailureCode.from(cause);
        // Browser errors can contain passwords in selectors, values, or nested causes.
        if (sensitive) return new ScenarioFailure(location + " [Gizli değer kullanılan koşumda hata ayrıntıları gizlendi]", code, null);
        if (Boolean.getBoolean("testtr.redactDiagnostics")) {
            if (cause instanceof UiContract.SafeObservationFailure)
                return new ScenarioFailure(location, code, cause);
            return new ScenarioFailure(location + " [Hata ayrıntıları gizlendi]", code, null);
        }
        return new ScenarioFailure(location, code, cause);
    }

    private String require(String value, String name) {
        if (value == null) throw new MissingTestValueException("Değer bulunamadı: " + name);
        return value;
    }
}
