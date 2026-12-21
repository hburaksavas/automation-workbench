package dev.testtr.runtime;

/** One adapter instance per scenario. Only the adapter owns release decisions. */
public interface BrowserSession extends AutoCloseable {
    Object prepare(ScenarioContext context);
    @Override void close();

    static Lease configured(ScenarioContext context) {
        String name = System.getProperty("testtr.playwrightAdapter");
        if (name == null) return null;
        try {
            var adapter = Class.forName(name, true, Thread.currentThread().getContextClassLoader())
                    .asSubclass(BrowserSession.class).getConstructor().newInstance();
            return new Lease(context, adapter);
        } catch (ReflectiveOperationException | ClassCastException e) {
            throw new IllegalStateException("Cannot instantiate testtr.playwrightAdapter", e);
        }
    }

    record Lease(ScenarioContext context, BrowserSession adapter) implements AutoCloseable {
        public <T> T prepare(Class<T> pageType) {
            try {
                return context.prepare(adapter, pageType);
            } catch (RuntimeException | AssertionError failure) {
                throw context.failure("testtr.playwrightAdapter.prepare", failure);
            }
        }

        @Override public void close() {
            try {
                adapter.close();
            } catch (RuntimeException | AssertionError failure) {
                throw context.failure("testtr.playwrightAdapter.close", failure);
            }
        }
    }
}
