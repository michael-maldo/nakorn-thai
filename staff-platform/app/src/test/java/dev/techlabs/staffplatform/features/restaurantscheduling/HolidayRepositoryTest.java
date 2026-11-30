package dev.techlabs.staffplatform.features.restaurantscheduling;

import com.google.gson.JsonParser;
import org.junit.Test;
import static org.junit.Assert.*;

public class HolidayRepositoryTest {
  @Test public void annualYearBoundaryAndLeapDayRemainDateOnly() {
    var body = HolidayRepository.body(" Break ", "2024-12-24", "2025-01-04", "ANNUAL", " Notes ", true, null);
    assertEquals("Break", body.get("name").getAsString());
    assertEquals("2024-12-24", body.get("startDate").getAsString());
    assertEquals("2025-01-04", body.get("endDate").getAsString());
    assertEquals("Notes", body.get("notes").getAsString());
    assertEquals("2024-02-29", HolidayRepository.body("Leap", "2024-02-29", "2024-02-29",
        "ANNUAL", "", false, null).get("startDate").getAsString());
  }
  @Test public void surchargeUsesExactDecimalAndRejectsInvalidValues() throws Exception {
    var body = HolidayRepository.body("X", "2026-01-01", "2026-01-01", "ONE_TIME", "", true, null, "12.50");
    assertEquals("12.50", body.get("surchargePercentage").getAsBigDecimal().toPlainString());
    assertEquals("0.00", HolidayRepository.percentage("0").toPlainString());
    assertEquals("100.00", HolidayRepository.percentage("100.00").toPlainString());
    for (String invalid : new String[] {"", "-0.01", "100.01", "12.501", "NaN"}) {
      assertThrows(IllegalArgumentException.class, () -> HolidayRepository.percentage(invalid));
    }
    var rows = HolidayRepository.decode(JsonParser.parseString(
        "{\"holidays\":[{\"id\":\"00000000-0000-0000-0000-000000000001\",\"name\":\"X\","
        + "\"startDate\":\"2026-01-01\",\"endDate\":\"2026-01-01\",\"recurrence\":\"ONE_TIME\","
        + "\"active\":true,\"version\":0,\"surchargePercentage\":12.50}]}").getAsJsonObject());
    assertEquals("12.50", rows.get(0).surchargePercentage.toPlainString());
  }
  @Test public void malformedResponseFailsInsteadOfDisplayingPartialData() {
    assertThrows(java.io.IOException.class, () -> HolidayRepository.decode(JsonParser.parseString(
        "{\"holidays\":[{\"id\":\"bad\"}]}").getAsJsonObject()));
  }
  @Test public void rejectsInvalidDatesAndBlankNames() {
    assertThrows(IllegalArgumentException.class, () -> HolidayRepository.body(" ", "2026-01-01",
        "2026-01-01", "ONE_TIME", "", true, null));
    assertThrows(IllegalArgumentException.class, () -> HolidayRepository.body("X", "2026-02-29",
        "2026-03-01", "ANNUAL", "", true, null));
    assertThrows(IllegalArgumentException.class, () -> HolidayRepository.body("X", "2026-01-01",
        "2027-01-01", "ANNUAL", "", true, null));
  }
}
