package pilot;

import com.microsoft.playwright.Page;
import dev.testtr.runtime.BrowserSession;
import dev.testtr.runtime.ScenarioContext;
import java.util.Map;

public final class AccountAdapter implements BrowserSession {
    private Account account;

    @Override public Page prepare(ScenarioContext context) {
        account = new Account();
        return account.page;
    }

    public static void balance(ScenarioContext context, Map<String, String> inputs) {
        context.session(AccountAdapter.class).account.balance();
    }

    @Override public void close() {
        if (account != null) account.close();
    }
}
