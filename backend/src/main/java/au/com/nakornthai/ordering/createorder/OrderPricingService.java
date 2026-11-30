package au.com.nakornthai.ordering.createorder;

import au.com.nakornthai.menu.domain.MenuPricing;
import au.com.nakornthai.menu.infrastructure.*;
import au.com.nakornthai.ordering.infrastructure.*;
import au.com.nakornthai.restaurant.domain.RestaurantSchedule;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Validates and prices a cart under the caller's transaction; creates only transient snapshots. */
@Service
public class OrderPricingService {
    private final EntityManager em;
    private ComboOrderPricing combos;
    @org.springframework.beans.factory.annotation.Autowired
    void configureCombos(ComboOrderPricing combos) { this.combos = combos; }
    public OrderPricingService(EntityManager em) { this.em = em; }

    public record PricedOrder(long totalMinor, List<OrderItemJpaEntity> items, List<OrderComboSnapshot> combos) {
        public PricedOrder(long totalMinor, List<OrderItemJpaEntity> items) { this(totalMinor, items, List.of()); }
        public PricedOrder { items = List.copyOf(items); combos = List.copyOf(combos); }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PricedOrder price(OrderJpaEntity order, List<CreateOrderRequest.Line> requested,
                             Instant checkoutAt, RestaurantSchedule restaurantSchedule) {
        if (requested.stream().anyMatch(line -> !line.isConfigurationValid()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid order line");
        if (requested.stream().anyMatch(line -> line.comboId() == null && line.collectionId() == null))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Collection is required for every new order line");
        MenuCatalogLock.read(em);
        var seen = new HashSet<String>();
        var lines = requested.stream().sorted(Comparator.comparing(CreateOrderRequest.Line::configurationKey)).toList();
        var snapshots = new ArrayList<OrderItemJpaEntity>();
        var comboSnapshots = new ArrayList<OrderComboSnapshot>();
        int expandedComponents = 0;
        int expandedOptions = 0;
        long total = 0;
        for (var line : lines) {
            if (!seen.add(line.configurationKey())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Duplicate order configuration");
            if (line.comboId() != null) {
                if (combos == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Combo Meals are unavailable");
                var combo = combos.price(line, checkoutAt, restaurantSchedule);
                try {
                    total = Math.addExact(total, combo.lineTotalMinor());
                } catch (ArithmeticException overflow) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Order total is too large");
                }
                expandedComponents = Math.addExact(expandedComponents, combo.expandedComponents());
                expandedOptions = Math.addExact(expandedOptions, combo.expandedOptions());
                if (expandedComponents > ComboOrderPricing.MAX_EXPANDED_COMPONENTS
                        || expandedOptions > ComboOrderPricing.MAX_EXPANDED_OPTIONS)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Reduce Combo Meal quantities to continue");
                comboSnapshots.add(combo);
                continue;
            }
            var variation = em.find(MenuItemVariationJpaEntity.class, line.variationId());
            if (variation == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "An item is no longer available");
            var item = variation.getMenuItem();
            var membership = em.find(MenuCollectionItemJpaEntity.class, new MenuAssociationId(line.collectionId(), item.getId()));
            if (membership == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Dish is not in the selected collection");
            var collection = membership.getCollection();
            if (membership.getCollectionCategory() != null &&
                    !membership.getCollectionCategory().getCollection().getId().equals(collection.getId()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Invalid collection category placement");
            if (!MenuCatalogRules.availability(collection, checkoutAt, restaurantSchedule).available())
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Selected collection is currently unavailable");
            if (!"PUBLISHED".equals(item.getStatus()) || !item.isAvailable() || !membership.effectiveCategory().isActive()
                    || !variation.isActive() || !variation.isAvailable())
                throw new ResponseStatusException(HttpStatus.CONFLICT, "An item is no longer available; review your cart");
            MenuPricing.Price price;
            try {
                price = MenuPricing.calculate(variation.getPriceMinor(), variation.isDefaultVariation(),
                        membership.getPriceOverrideMinor(), MenuCatalogRules.groups(item), line.selectedOptions().stream().map(o ->
                        new MenuPricing.Selection(o.optionId(), o.quantity())).toList());
                total = Math.addExact(total, Math.multiplyExact(price.unitPrice(), line.quantity()));
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid instanceof ArithmeticException ? "Order total is too large" : invalid.getMessage());
            }
            if (line.expectedUnitPriceMinor() != price.unitPrice())
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A price changed; review your cart before ordering");
            var snapshot = new OrderItemJpaEntity(); snapshot.setOrder(order); snapshot.setVariationId(variation.getId());
            snapshot.setSnapshotVersion((short) 1); snapshot.setCollectionId(collection.getId());
            snapshot.setCollectionName(collection.getName()); snapshot.setCollectionSlug(collection.getSlug());
            snapshot.setVariationBasePriceMinor(price.variationBase()); snapshot.setCollectionPriceOverrideMinor(price.appliedOverride());
            snapshot.setDishName(item.getName()); snapshot.setVariationName(variation.getName());
            snapshot.setQuantity(line.quantity()); snapshot.setUnitPriceMinor(price.unitPrice());
            for (var chosen : price.options()) {
                var option = new OrderItemOptionJpaEntity(); option.setOrderItem(snapshot); option.setOptionId(chosen.optionId());
                option.setOptionGroupName(chosen.groupName()); option.setOptionName(chosen.optionName());
                option.setPriceDeltaMinor(chosen.delta()); option.setQuantity(chosen.quantity()); option.setCreatedAt(checkoutAt);
                snapshot.getSelectedOptions().add(option);
            }
            snapshots.add(snapshot);
        }
        return new PricedOrder(total, snapshots, comboSnapshots);
    }
}
