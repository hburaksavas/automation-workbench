package dev.testtr.runtime;

import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BrowserSessionTest {
    @Test void failedLoginIsReleasedWithoutLeakingSecretsOrMaskingTheFailure() {
        var context = new ScenarioContext();
        BrowserSession broken = new BrowserSession() {
            public Object prepare(ScenarioContext scenario) {
                scenario.markSensitive();
                throw new IllegalArgumentException("private-value");
            }
            public void close() { throw new IllegalStateException("private-value"); }
        };
        AssertionError primary = assertThrows(AssertionError.class, () -> {
            try (var lease = new BrowserSession.Lease(context, broken)) {
                lease.prepare(Object.class);
            }
        });
        assertTrue(primary.getMessage().contains(".prepare"));
        assertNull(primary.getCause());
        assertEquals(1, primary.getSuppressed().length);
        assertTrue(primary.getSuppressed()[0].getMessage().contains(".close"));
        assertNull(primary.getSuppressed()[0].getCause());
    }

    @Test void concurrentScenariosBorrowIndependentPages() throws Exception {
        var barrier = new CyclicBarrier(2);
        class Borrowed implements BrowserSession {
            final Object page = new Object();
            boolean released;
            public Object prepare(ScenarioContext context) { return page; }
            public void close() { released = true; }
        }
        Callable<Object> task = () -> {
            var adapter = new Borrowed();
            var context = new ScenarioContext();
            try (var lease = new BrowserSession.Lease(context, adapter)) {
                assertSame(adapter.page, lease.prepare(Object.class));
                barrier.await(10, TimeUnit.SECONDS);
                assertSame(adapter, context.session(Borrowed.class));
                assertFalse(adapter.released);
            }
            assertTrue(adapter.released);
            return adapter.page;
        };
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(task);
            var second = pool.submit(task);
            assertNotSame(first.get(), second.get());
        } finally { pool.shutdownNow(); }
    }
}
