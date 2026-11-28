package au.com.nakornthai.restaurant.holidays;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HolidaySurchargeResolverTest {
    private HolidayDefinition holiday(String id, String start, String end, HolidayRecurrence recurrence,
                                      String percent, boolean active) {
        var row = mock(HolidayDefinition.class);
        when(row.getId()).thenReturn(UUID.fromString(id));
        when(row.getName()).thenReturn(id);
        when(row.getStartDate()).thenReturn(LocalDate.parse(start));
        when(row.getEndDate()).thenReturn(LocalDate.parse(end));
        when(row.getRecurrence()).thenReturn(recurrence);
        when(row.getSurchargePercentage()).thenReturn(new BigDecimal(percent));
        when(row.isActive()).thenReturn(active);
        return row;
    }
    private static final String A = "00000000-0000-0000-0000-000000000001";
    private static final String B = "00000000-0000-0000-0000-000000000002";

    @Test void resolvesInclusiveCrossYearAndTiesWithoutStacking() {
        var a = holiday(A, "2026-12-24", "2027-01-03", HolidayRecurrence.ANNUAL, "12.50", true);
        var b = holiday(B, "2027-01-01", "2027-01-03", HolidayRecurrence.ONE_TIME, "12.50", true);
        assertEquals(UUID.fromString(A), HolidaySurchargeResolver.resolve(LocalDate.parse("2027-01-01"), List.of(b, a)).id());
        assertEquals(UUID.fromString(A), HolidaySurchargeResolver.resolve(LocalDate.parse("2028-12-24"), List.of(a)).id());
        assertEquals(UUID.fromString(A), HolidaySurchargeResolver.resolve(LocalDate.parse("2029-01-03"), List.of(a)).id());
        assertNull(HolidaySurchargeResolver.resolve(LocalDate.parse("2029-01-04"), List.of(a)).id());
    }
    @Test void ignoresInactiveAndZeroAndChoosesHighest() {
        var low = holiday(A, "2027-05-01", "2027-05-02", HolidayRecurrence.ONE_TIME, "10.00", true);
        var high = holiday(B, "2027-05-01", "2027-05-01", HolidayRecurrence.ONE_TIME, "15.00", true);
        var inactive = holiday(B, "2027-05-01", "2027-05-01", HolidayRecurrence.ONE_TIME, "100.00", false);
        var zero = holiday(B, "2027-05-01", "2027-05-01", HolidayRecurrence.ONE_TIME, "0.00", true);
        assertEquals(new BigDecimal("15.00"), HolidaySurchargeResolver.resolve(LocalDate.parse("2027-05-01"), List.of(low, high, inactive, zero)).percentage());
        assertNull(HolidaySurchargeResolver.resolve(LocalDate.parse("2027-05-01"), List.of(inactive, zero)).id());
        assertNull(HolidaySurchargeResolver.resolve(LocalDate.parse("2027-05-03"), List.of(low)).id());
    }
    @Test void leapEndpointsSkipInvalidYearsAndTimezoneIsRestaurantLocal() {
        var leap = holiday(A, "2024-02-29", "2024-02-29", HolidayRecurrence.ANNUAL, "5.00", true);
        assertNull(HolidaySurchargeResolver.resolve(LocalDate.parse("2025-02-28"), List.of(leap)).id());
        assertNotNull(HolidaySurchargeResolver.resolve(LocalDate.parse("2028-02-29"), List.of(leap)).id());
        assertEquals(LocalDate.parse("2027-01-01"), HolidaySurchargeResolver.immediateDate(
                Instant.parse("2026-12-31T13:30:00Z"), ZoneId.of("Australia/Melbourne")));
    }
    @Test void calculatesWithHalfUpAndCheckedMinorUnits() {
        var result = HolidaySurchargeCalculation.calculate(8550, new BigDecimal("15.00"));
        assertEquals(1283, result.surchargeMinor()); assertEquals(9833, result.totalMinor());
        assertEquals(0, HolidaySurchargeCalculation.calculate(1, BigDecimal.ZERO).surchargeMinor());
        assertEquals(99, HolidaySurchargeCalculation.calculate(99, new BigDecimal("100.00")).surchargeMinor());
        assertThrows(IllegalArgumentException.class, () -> HolidaySurchargeCalculation.calculate(100, new BigDecimal("1.234")));
        assertThrows(ArithmeticException.class, () -> HolidaySurchargeCalculation.calculate(Long.MAX_VALUE, new BigDecimal("100.00")));
    }
}
