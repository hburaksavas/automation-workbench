package pilot;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExistingTest {
    @Test void currency() { assertEquals("TRY", java.util.Currency.getInstance("TRY").getCurrencyCode()); }
}
