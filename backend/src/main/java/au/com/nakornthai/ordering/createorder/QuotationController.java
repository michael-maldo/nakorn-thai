package au.com.nakornthai.ordering.createorder;

import au.com.nakornthai.ordering.createorder.CreateOrderRequest.Line;
import au.com.nakornthai.ordering.infrastructure.OrderFinancialSnapshot;
import au.com.nakornthai.ordering.infrastructure.OrderJpaEntity;
import au.com.nakornthai.restaurant.availability.RestaurantAvailabilityService;
import au.com.nakornthai.restaurant.domain.RestaurantClosedException;
import au.com.nakornthai.restaurant.orderingsettings.OrderingSettingsHandler;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders/quote")
@RequiredArgsConstructor
public class QuotationController {
    private final EffectiveOrderPricing pricing;
    private final QuotationService quotations;
    private final RestaurantAvailabilityService availability;
    private final OrderingSettingsHandler ordering;
    private final Clock clock;

    public record Request(@NotEmpty @Size(max=30) List<@Valid @NotNull Line> items) {}
    public record Option(UUID optionId, String name, long priceDeltaMinor, int quantity) {}
    public record Item(UUID variationId, UUID collectionId, String dishName, String variationName,
                       int quantity, long unitPriceMinor, List<Option> selectedOptions) {}
    public record Response(List<Item> items, String currency, OrderFinancialSnapshot financialSnapshot,
                           long totalMinor, String quotationToken, Instant expiresAt,
                           List<au.com.nakornthai.ordering.infrastructure.OrderComboSnapshot> comboLines) {}

    @PostMapping
    @Transactional
    public ResponseEntity<Response> quote(@Valid @RequestBody Request request) {
        ordering.requireAcceptingOrders();
        var now = clock.instant();
        var schedule = availability.schedule();
        if (!schedule.isOpen(now)) throw new RestaurantClosedException();
        var result = pricing.price(new OrderJpaEntity(), request.items(), now, schedule);
        var token = quotations.issue(result);
        var items = result.items().items().stream().map(item -> new Item(item.getVariationId(), item.getCollectionId(),
                item.getDishName(), item.getVariationName(), item.getQuantity(), item.getUnitPriceMinor(),
                item.getSelectedOptions().stream().map(option -> new Option(option.getOptionId(), option.getOptionName(),
                        option.getPriceDeltaMinor(), option.getQuantity())).toList())).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                new Response(items, "AUD", result.financial(), result.totalMinor(), token.token(), token.expiresAt(), result.items().combos()));
    }
}
