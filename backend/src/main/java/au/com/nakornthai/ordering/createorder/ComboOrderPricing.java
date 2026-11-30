package au.com.nakornthai.ordering.createorder;

import au.com.nakornthai.menu.managecombo.ComboMealService;
import au.com.nakornthai.ordering.infrastructure.OrderComboSnapshot;
import au.com.nakornthai.restaurant.domain.RestaurantSchedule;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ComboOrderPricing {
    static final int MAX_EXPANDED_COMPONENTS = 4_000;
    static final int MAX_EXPANDED_OPTIONS = 8_000;
    static final long MAX_DISPLAYABLE_MINOR = 100_000_000L;

    private final ComboMealService catalogue;
    private final boolean enabled;

    public ComboOrderPricing(ComboMealService catalogue, @Value("${nakorn.combo-ordering.enabled:false}") boolean enabled) {
        this.catalogue = catalogue;
        this.enabled = enabled;
    }

    public record Offer(OrderComboSnapshot line, String description, ComboMealService.Image image,
                        java.math.BigDecimal savingsPercentage, int displayOrder, boolean available) {}

    public List<Offer> offers(Instant at, RestaurantSchedule schedule, boolean orderingEnabled) {
        if (!enabled) return List.of();
        boolean available = orderingEnabled && schedule.isOpen(at);
        return catalogue.availableForOrdering(at, schedule).stream()
                .filter(combo -> combo.effectivePriceMinor() <= MAX_DISPLAYABLE_MINOR
                        && combo.standardPriceMinor() <= MAX_DISPLAYABLE_MINOR)
                .map(combo -> new Offer(snapshot(combo, 1), combo.description(), combo.image(),
                        combo.savingsPercentage(), combo.displayOrder(), available))
                .filter(offer -> offer.line().expandedComponents() <= MAX_EXPANDED_COMPONENTS
                        && offer.line().expandedOptions() <= MAX_EXPANDED_OPTIONS)
                .toList();
    }

    public boolean enabled() { return enabled; }

    public OrderComboSnapshot price(CreateOrderRequest.Line request, Instant at, RestaurantSchedule schedule) {
        if (!enabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Combo Meals ordering is unavailable");
        ComboMealService.View combo;
        try {
            combo = catalogue.forOrdering(request.comboId(), at, schedule);
        } catch (ResponseStatusException error) {
            if (error.getStatusCode().value() == 404)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Combo Meal " + request.comboId() + " is no longer available");
            throw error;
        }
        if (!combo.available())
            throw new ResponseStatusException(HttpStatus.CONFLICT, combo.name() + " is currently unavailable. Review your cart.");
        return snapshot(combo, request.quantity());
    }

    private OrderComboSnapshot snapshot(ComboMealService.View combo, int quantity) {
        var ids = catalogue.componentIds(combo.id());
        var components = new ArrayList<OrderComboSnapshot.Component>();
        try {
            for (var component : combo.components()) {
                int expanded = Math.multiplyExact(component.quantity(), quantity);
                var options = component.fixedOptions().stream().map(option -> new OrderComboSnapshot.Option(
                        option.optionId(), option.groupName(), option.optionName(), option.delta(), option.quantity(),
                        Math.multiplyExact(expanded, option.quantity()))).toList();
                components.add(new OrderComboSnapshot.Component(ids.get(component.displayOrder()), component.itemId(),
                        component.itemName(), component.variationId(), component.variationName(), component.collectionId(),
                        component.collectionName(), component.quantity(), expanded, component.unitPriceMinor(),
                        Math.multiplyExact(component.unitPriceMinor(), expanded), options));
            }
            long standardTotal = Math.multiplyExact(combo.standardPriceMinor(), quantity);
            long sellingTotal = Math.multiplyExact(combo.effectivePriceMinor(), quantity);
            if (standardTotal > MAX_DISPLAYABLE_MINOR || sellingTotal > MAX_DISPLAYABLE_MINOR)
                throw new ArithmeticException("Combo total is too large for checkout");
            return new OrderComboSnapshot(combo.id(), combo.name(), quantity, combo.standardPriceMinor(),
                    combo.overridePriceMinor(), combo.effectivePriceMinor(),
                    standardTotal, sellingTotal,
                    Math.multiplyExact(combo.savingsMinor(), quantity), combo.currency(), components);
        } catch (ArithmeticException overflow) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Combo Meal value is too large");
        }
    }
}
