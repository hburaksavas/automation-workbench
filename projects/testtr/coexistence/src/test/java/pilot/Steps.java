package pilot;

import io.cucumber.java.*;
import io.cucumber.java.en.*;
import static org.junit.jupiter.api.Assertions.*;

public class Steps {
    private Account account;
    @Before("@pilot") public void login() { account = new Account(); }
    @After("@pilot") public void logout() { if (account != null) account.close(); }
    @When("I open the balance") public void open() { account.balance(); }
    @Then("my balance is displayed") public void verify() { assertEquals("120 TL", account.page.textContent("output")); }
    @Then("help is available") public void help() { assertNotNull(getClass().getResource("/account.html")); }
}
