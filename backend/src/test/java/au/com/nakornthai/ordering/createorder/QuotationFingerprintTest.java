package au.com.nakornthai.ordering.createorder;

import static org.junit.jupiter.api.Assertions.*;
import au.com.nakornthai.ordering.infrastructure.*;
import java.math.BigDecimal;
import au.com.nakornthai.restaurant.holidays.HolidaySurchargeResolver;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class QuotationFingerprintTest {
    private static OrderItemJpaEntity item(UUID variation, int quantity) {
        var item = new OrderItemJpaEntity();
        item.setCollectionId(UUID.fromString("10000000-0000-0000-0000-000000000000"));
        item.setVariationId(variation);
        item.setQuantity(quantity);
        item.setUnitPriceMinor(1000);
        item.setVariationBasePriceMinor(1000L);
        return item;
    }
    private static OrderFinancialSnapshot financial() {
        return new OrderFinancialSnapshot(3000, null, null, new BigDecimal("0.00"), 0, LocalDate.of(2026, 1, 1));
    }
    @Test void lineOrderIsCanonicalAndQuantityIsBound() {
        var a = item(UUID.fromString("20000000-0000-0000-0000-000000000000"), 1);
        var b = item(UUID.fromString("30000000-0000-0000-0000-000000000000"), 2);
        byte[] original = QuotationFingerprint.calculate(List.of(a,b), financial(), 3000, "AUD", false);
        assertArrayEquals(original, QuotationFingerprint.calculate(List.of(b,a), financial(), 3000, "AUD", false));
        b.setQuantity(3);
        assertFalse(java.util.Arrays.equals(original, QuotationFingerprint.calculate(List.of(a,b), financial(), 3000, "AUD", false)));
    }
    @Test void financialPolicyAndPriceAreBound() {
        var item = item(UUID.randomUUID(), 1);
        byte[] original = QuotationFingerprint.calculate(List.of(item), financial(), 3000, "AUD", false);
        assertFalse(java.util.Arrays.equals(original, QuotationFingerprint.calculate(List.of(item), financial(), 3000, "AUD", true)));
        item.setUnitPriceMinor(1100);
        assertFalse(java.util.Arrays.equals(original, QuotationFingerprint.calculate(List.of(item), financial(), 3000, "AUD", false)));
    }
    @Test void crossingRestaurantMidnightInvalidatesStillUnexpiredQuote() {
        var melbourne = ZoneId.of("Australia/Melbourne");
        var before = Instant.parse("2026-12-24T12:59:59Z");
        var after = before.plusSeconds(1);
        var beforeDate = HolidaySurchargeResolver.immediateDate(before, melbourne);
        var afterDate = HolidaySurchargeResolver.immediateDate(after, melbourne);
        assertEquals(LocalDate.of(2026, 12, 24), beforeDate);
        assertEquals(LocalDate.of(2026, 12, 25), afterDate);

        var items = List.of(item(UUID.randomUUID(), 1));
        var ordinary = new OrderFinancialSnapshot(1000, null, null, BigDecimal.ZERO, 0, beforeDate);
        var holiday = new OrderFinancialSnapshot(1000, UUID.randomUUID(), "Christmas Day",
                new BigDecimal("15.00"), 150, afterDate);
        var lifetime = Duration.ofMinutes(5);
        var issuer = new QuotationTokens(new byte[32], Clock.fixed(before, ZoneOffset.UTC), lifetime);
        var verifier = new QuotationTokens(new byte[32], Clock.fixed(after, ZoneOffset.UTC), lifetime);
        var oldFingerprint = QuotationFingerprint.calculate(items, ordinary, 1000, "AUD", true);
        var newFingerprint = QuotationFingerprint.calculate(items, holiday, 1150, "AUD", true);
        var token = issuer.issue(oldFingerprint).token();
        assertEquals(QuotationTokens.Result.VALID, verifier.verify(token, oldFingerprint));
        assertEquals(QuotationTokens.Result.CHANGED, verifier.verify(token, newFingerprint));
    }
}
