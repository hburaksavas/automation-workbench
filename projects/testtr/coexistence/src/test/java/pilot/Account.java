package pilot;

import com.microsoft.playwright.*;
import java.nio.file.Path;

public final class Account implements AutoCloseable {
    private final Playwright engine = Playwright.create();
    public final Page page;

    public Account() {
        try {
            page = engine.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome")).newPage();
            page.navigate(Path.of("src/test/resources/account.html").toUri().toString());
            page.fill("#user", "demo");
            page.click("#login");
            System.out.println("ACCOUNT_LOGIN");
        } catch (RuntimeException | Error failure) {
            try { engine.close(); } catch (RuntimeException close) { failure.addSuppressed(close); }
            throw failure;
        }
    }

    public void balance() { page.click("#balance"); }

    public void close() {
        engine.close();
        System.out.println("ACCOUNT_CLOSED");
    }
}
