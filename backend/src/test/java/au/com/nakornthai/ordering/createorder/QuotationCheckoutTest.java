package au.com.nakornthai.ordering.createorder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import au.com.nakornthai.ordering.infrastructure.*;
import au.com.nakornthai.notification.contactverification.ContactVerificationHandler;
import au.com.nakornthai.notification.orderconfirmation.SendOrderConfirmationHandler;
import au.com.nakornthai.restaurant.availability.RestaurantAvailabilityService;
import au.com.nakornthai.restaurant.domain.*;
import au.com.nakornthai.restaurant.orderingsettings.OrderingSettingsHandler;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class QuotationCheckoutTest {
    @Test void surchargeWithoutConfirmationHasNoSideEffects() {
        var em = mock(EntityManager.class, RETURNS_DEEP_STUBS);
        var verification = mock(ContactVerificationHandler.class);
        var notification = mock(SendOrderConfirmationHandler.class);
        var availability = mock(RestaurantAvailabilityService.class);
        var at = Instant.parse("2026-09-07T08:00:00Z");
        when(availability.schedule()).thenReturn(new RestaurantSchedule(ZoneId.of("Australia/Melbourne"),
                List.of(new OpeningHours(1, LocalTime.of(11,0), LocalTime.of(22,0), true)), Set.of()));
        var effective = mock(EffectiveOrderPricing.class);
        var financial = new OrderFinancialSnapshot(1000, UUID.randomUUID(), "Holiday", new BigDecimal("10.00"), 100, LocalDate.of(2026,9,7));
        when(effective.price(any(), any(), any(), any())).thenReturn(
                new EffectiveOrderPricing.Result(new OrderPricingService.PricedOrder(1000, List.of()), financial, 1100, true));
        var handler = new CreateOrderHandler(em, new OrderMapper(), mock(OrderingSettingsHandler.class),
                availability, Clock.fixed(at, ZoneOffset.UTC), verification, notification);
        handler.configureQuotation(effective, mock(QuotationService.class));
        var request = new CreateOrderRequest(UUID.randomUUID(), "a".repeat(64), "Test", "0400000000", "", List.of());
        var error = assertThrows(QuotationException.class, () -> handler.handle(request));
        assertEquals("QUOTATION_REQUIRED", error.code());
        verifyNoInteractions(verification, notification);
        verify(em, never()).persist(any());
    }

    @Test void configuredKeyAndLifetimeAreValidated() {
        var clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        assertThrows(IllegalArgumentException.class, () -> new QuotationService(clock, "", 10));
        var unavailable = new QuotationService(clock, "", 300);
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> unavailable.issue(new byte[32]));
        var service = new QuotationService(clock, Base64.getEncoder().encodeToString(new byte[32]), 300);
        byte[] digest = new byte[32];
        assertEquals(QuotationTokens.Result.VALID, service.verify(service.issue(digest).token(), digest));
    }
}
