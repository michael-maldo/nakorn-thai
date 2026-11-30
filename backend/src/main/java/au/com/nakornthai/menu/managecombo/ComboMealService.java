package au.com.nakornthai.menu.managecombo;

import au.com.nakornthai.menu.domain.MenuPricing;
import au.com.nakornthai.menu.infrastructure.*;
import au.com.nakornthai.restaurant.availability.RestaurantAvailabilityService;
import au.com.nakornthai.restaurant.configuration.ConfigurationHandler;
import au.com.nakornthai.restaurant.domain.RestaurantSchedule;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional
public class ComboMealService {
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final RestaurantAvailabilityService restaurant;
    private final ConfigurationHandler audit;
    private final Clock clock;

    private record PricingContext(RestaurantSchedule schedule, Instant now) {}
    private record Definition(UUID id, String name, String description, UUID imageId, Long overridePriceMinor,
                              boolean active, int displayOrder, Instant createdAt, Instant updatedAt, long version) {}
    private record Selection(UUID variationId, UUID collectionId, List<ComboMealRequest.Option> options) {}
    public record Image(UUID id, String url, String altText) {}
    public record Eligible(UUID variationId, UUID collectionId, UUID itemId, String itemName, String variationName,
                           String collectionName, String categoryName, Image image, long basePriceMinor,
                           List<MenuPricing.Group> groups, boolean available, String availabilityReason) {}
    public record Component(UUID variationId, UUID collectionId, UUID itemId, String itemName, String variationName,
                            String collectionName, int quantity, int displayOrder, List<ComboMealRequest.Option> options,
                            List<MenuPricing.Chosen> fixedOptions, Long unitPriceMinor, Long lineTotalMinor,
                            boolean available, String availabilityReason, String configurationError) {}
    public record View(UUID id, String name, String description, Image image, Long overridePriceMinor, boolean active,
                       int displayOrder, Instant createdAt, Instant updatedAt, Long version, List<Component> components,
                       Long standardPriceMinor, Long effectivePriceMinor, long savingsMinor, BigDecimal savingsPercentage,
                       boolean available, List<String> availabilityReasons, String pricingWarning, String currency) {}

    private PricingContext lockedCatalogue(boolean write) {
        var schedule = restaurant.schedule();
        if (write) MenuCatalogLock.write(em);
        else MenuCatalogLock.read(em);
        return new PricingContext(schedule, clock.instant());
    }

    public List<View> list() {
        var context = lockedCatalogue(false);
        return definitions("SELECT * FROM combo_meal ORDER BY display_order, name, id").stream()
                .map(row -> view(row, components(row.id()), context, false)).toList();
    }

    public View get(UUID id) {
        var context = lockedCatalogue(false);
        return view(require(id, false), components(id), context, false);
    }

    public View forOrdering(UUID id, Instant at, RestaurantSchedule schedule) {
        MenuCatalogLock.read(em);
        return view(require(id, false), components(id), new PricingContext(schedule, at), false);
    }

    public List<View> availableForOrdering(Instant at, RestaurantSchedule schedule) {
        MenuCatalogLock.read(em);
        var context = new PricingContext(schedule, at);
        return definitions("SELECT * FROM combo_meal WHERE active ORDER BY display_order, name, id").stream()
                .map(row -> view(row, components(row.id()), context, false)).filter(View::available).toList();
    }

    public List<UUID> componentIds(UUID id) {
        return jdbc.query("SELECT id FROM combo_meal_component WHERE combo_id=? ORDER BY display_order",
                (row, index) -> row.getObject(1, UUID.class), id);
    }

    public View preview(ComboMealRequest request) {
        var context = lockedCatalogue(false);
        var previous = request.version() == null ? null : require(request.id(), false);
        if (previous != null) checkVersion(previous, request.version());
        var components = normalize(request.components());
        return validated(draft(request.id(), request, previous, context.now()), previous, components, context);
    }

    public View save(UUID id, ComboMealRequest request) {
        var context = lockedCatalogue(true);
        if (id != null && request.id() != null && !id.equals(request.id())) throw bad("Combo ID does not match the request");
        var previous = id == null ? null : require(id, true);
        if (previous != null) checkVersion(previous, request.version());
        else if (request.version() != null) throw bad("A new combo cannot include a version");
        var key = id != null ? id : request.id() != null ? request.id() : UUID.randomUUID();
        var definition = draft(key, request, previous, context.now());
        var components = normalize(request.components());
        var result = validated(definition, previous, components, context);
        if (previous == null) {
            int inserted = jdbc.update("""
                INSERT INTO combo_meal(id,name,description,image_id,override_price_minor,active,display_order,created_at,updated_at,version)
                VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT (id) DO NOTHING
                """, key, definition.name(), definition.description(), definition.imageId(), definition.overridePriceMinor(),
                    definition.active(), definition.displayOrder(), Timestamp.from(definition.createdAt()),
                    Timestamp.from(definition.updatedAt()), definition.version());
            if (inserted == 0) throw conflict("This combo already exists. Reload before saving again.");
        } else {
            jdbc.update("""
                UPDATE combo_meal SET name=?,description=?,image_id=?,override_price_minor=?,active=?,display_order=?,updated_at=?,version=?
                WHERE id=?
                """, definition.name(), definition.description(), definition.imageId(), definition.overridePriceMinor(),
                    definition.active(), definition.displayOrder(), Timestamp.from(definition.updatedAt()), definition.version(), key);
            jdbc.update("DELETE FROM combo_meal_component WHERE combo_id=?", key);
        }
        for (Component component : result.components()) {
            var componentId = UUID.randomUUID();
            jdbc.update("INSERT INTO combo_meal_component VALUES (?,?,?,?,?,?,?)", componentId, key, component.itemId(),
                    component.variationId(), component.collectionId(), component.quantity(), component.displayOrder());
            for (var option : component.options()) {
                jdbc.update("""
                    INSERT INTO combo_meal_component_option(component_id,menu_item_id,option_group_id,option_id,quantity)
                    SELECT ?,menu_item_id,option_group_id,option_id,? FROM menu_item_option_price WHERE menu_item_id=? AND option_id=?
                    """, componentId, option.quantity(), component.itemId(), option.optionId());
            }
        }
        Set<String> fields = new HashSet<>(Set.of("name", "description", "imageId", "displayOrder", "components"));
        if (previous == null || !Objects.equals(previous.overridePriceMinor(), definition.overridePriceMinor())) fields.add("overridePriceMinor");
        if (previous == null || previous.active() != definition.active()) fields.add("active");
        record(previous == null ? "COMBO_CREATED" : "COMBO_UPDATED", key, fields);
        return result;
    }

    public void delete(UUID id, long version) {
        MenuCatalogLock.write(em);
        var row = require(id, true);
        checkVersion(row, version);
        jdbc.update("DELETE FROM combo_meal WHERE id=?", id);
        record("COMBO_DELETED", id, Set.of());
    }

    public List<Eligible> eligible() {
        var context = lockedCatalogue(false);
        return em.createQuery("""
                from MenuCollectionItemJpaEntity m order by m.menuItem.name, m.collection.name, m.menuItem.id, m.collection.id
                """, MenuCollectionItemJpaEntity.class).getResultList().stream().flatMap(membership -> {
            var item = membership.getMenuItem();
            var groups = MenuCatalogRules.groups(item);
            var image = item.getImages().stream().sorted(Comparator.comparing(MenuItemImageJpaEntity::isPrimary).reversed()
                    .thenComparingInt(MenuItemImageJpaEntity::getDisplayOrder).thenComparing(MenuItemImageJpaEntity::getId))
                    .findFirst().map(ComboMealService::image).orElse(null);
            return item.getVariations().stream().sorted(Comparator.comparing(MenuItemVariationJpaEntity::getName)
                    .thenComparing(MenuItemVariationJpaEntity::getId)).map(variation -> {
                var reason = availability(membership, variation, context);
                Long override = membership.getPriceOverrideMinor();
                long base = variation.isDefaultVariation() && override != null ? override : variation.getPriceMinor();
                return new Eligible(variation.getId(), membership.getCollection().getId(), item.getId(),
                        item.getName(), variation.getName(), membership.getCollection().getName(),
                        membership.effectiveCategory().getName(), image, base, groups, reason == null, reason);
            });
        }).toList();
    }

    private View validated(Definition draft, Definition previous, List<ComboMealRequest.Component> components, PricingContext context) {
        boolean sameComponents = previous != null && components(previous.id()).equals(components);
        var value = view(draft, components, context, !sameComponents);
        var override = draft.overridePriceMinor();
        if (override != null && (previous == null || !override.equals(previous.overridePriceMinor()))
                && (value.standardPriceMinor() == null || override > value.standardPriceMinor())) {
            throw bad("Special combo price must be no greater than the current standard price");
        }
        return value;
    }

    private View view(Definition row, List<ComboMealRequest.Component> requested, PricingContext context, boolean strict) {
        var components = new ArrayList<Component>();
        var reasons = new LinkedHashSet<String>();
        if (!row.active()) reasons.add("COMBO_INACTIVE");
        Long standard = 0L;
        for (var request : requested) {
            var component = price(request, components.size(), context, strict);
            components.add(component);
            if (!component.available()) reasons.add(component.availabilityReason());
            try {
                standard = standard == null || component.lineTotalMinor() == null
                        ? null : Math.addExact(standard, component.lineTotalMinor());
            } catch (ArithmeticException overflow) {
                if (strict) throw bad("Combined price is too large");
                standard = null;
                reasons.add("PRICE_OVERFLOW");
            }
        }
        Long effective = row.overridePriceMinor() != null ? row.overridePriceMinor() : standard;
        long savings = standard == null || effective == null ? 0 : Math.max(0L, standard - effective);
        BigDecimal rate = savings == 0 ? null : BigDecimal.valueOf(savings).movePointRight(2)
                .divide(BigDecimal.valueOf(standard), 2, RoundingMode.HALF_UP);
        String warning = standard == null ? "Current standard price is unavailable. Review the components."
                : effective != null && effective > standard ? "Special combo price exceeds the current standard price." : null;
        Image image = row.imageId() == null ? null : Optional.ofNullable(em.find(MenuItemImageJpaEntity.class, row.imageId()))
                .map(ComboMealService::image).orElse(null);
        if (row.imageId() != null && image == null) throw bad("Choose an existing menu image");
        boolean available = reasons.isEmpty() && standard != null && !components.isEmpty();
        return new View(row.id(), row.name(), row.description(), image, row.overridePriceMinor(), row.active(),
                row.displayOrder(), row.createdAt(), row.updatedAt(), row.version(), List.copyOf(components),
                standard, effective, savings, rate, available, List.copyOf(reasons), warning, "AUD");
    }

    private Component price(ComboMealRequest.Component request, int order, PricingContext context, boolean strict) {
        var variation = em.find(MenuItemVariationJpaEntity.class, request.variationId());
        if (variation == null) throw bad("Select an existing menu variation");
        var item = variation.getMenuItem();
        var membership = em.find(MenuCollectionItemJpaEntity.class, new MenuAssociationId(request.collectionId(), item.getId()));
        if (membership == null) throw bad("The dish is not a member of the selected collection");
        var reason = availability(membership, variation, context);
        Long unit = null;
        Long line = null;
        var options = List.<MenuPricing.Chosen>of();
        String error = null;
        try {
            var price = MenuPricing.calculate(variation.getPriceMinor(), variation.isDefaultVariation(),
                    membership.getPriceOverrideMinor(), MenuCatalogRules.groups(item), request.options().stream()
                            .map(o -> new MenuPricing.Selection(o.optionId(), o.quantity())).toList());
            line = Math.multiplyExact(price.unitPrice(), request.quantity());
            unit = price.unitPrice();
            options = price.options();
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            error = invalid instanceof ArithmeticException ? "Component price is too large" : invalid.getMessage();
            if (strict) throw bad(item.getName() + ": " + error);
            reason = "INVALID_COMPONENT_CONFIGURATION";
        }
        return new Component(variation.getId(), request.collectionId(), item.getId(), item.getName(), variation.getName(),
                membership.getCollection().getName(), request.quantity(), order, request.options(), options, unit, line,
                reason == null, reason, error);
    }

    private static String availability(MenuCollectionItemJpaEntity membership, MenuItemVariationJpaEntity variation,
                                       PricingContext context) {
        var collection = MenuCatalogRules.availability(membership.getCollection(), context.now(), context.schedule());
        if (!collection.available()) return collection.reason();
        if (!"PUBLISHED".equals(membership.getMenuItem().getStatus()) || !membership.getMenuItem().isAvailable())
            return "DISH_UNAVAILABLE";
        if (membership.getCollectionCategory() != null &&
                !membership.getCollectionCategory().getCollection().getId().equals(membership.getCollection().getId()))
            return "INVALID_COLLECTION_CATEGORY";
        if (!membership.effectiveCategory().isActive()) return "CATEGORY_UNAVAILABLE";
        if (!variation.isActive() || !variation.isAvailable()) return "VARIATION_UNAVAILABLE";
        return null;
    }

    private static Image image(MenuItemImageJpaEntity image) {
        return new Image(image.getId(), "/media/menu/" + image.getStorageKey(), image.getAltText());
    }

    static List<ComboMealRequest.Component> normalize(List<ComboMealRequest.Component> requested) {
        var quantities = new LinkedHashMap<Selection, Integer>();
        for (var component : requested) {
            var options = component.options().stream().sorted(Comparator.comparing(ComboMealRequest.Option::optionId)).toList();
            if (options.stream().map(ComboMealRequest.Option::optionId).distinct().count() != options.size())
                throw bad("An option may appear only once in a component");
            var selection = new Selection(component.variationId(), component.collectionId(), options);
            if (quantities.merge(selection, component.quantity(), Integer::sum) > 20)
                throw bad("A component can have at most 20 units");
        }
        return quantities.entrySet().stream().map(e -> new ComboMealRequest.Component(e.getKey().variationId(),
                e.getKey().collectionId(), e.getValue(), e.getKey().options())).toList();
    }

    private static Definition draft(UUID id, ComboMealRequest request, Definition prior, Instant now) {
        return new Definition(id, request.name().strip(), request.description() == null ? "" : request.description().strip(),
                request.imageId(), request.overridePriceMinor(), request.active(), request.displayOrder(),
                prior == null ? now : prior.createdAt(), now, prior == null ? 0 : prior.version() + 1);
    }

    private List<Definition> definitions(String sql, Object... parameters) {
        return jdbc.query(sql, (rs, n) -> new Definition(rs.getObject("id", UUID.class), rs.getString("name"),
                rs.getString("description"), rs.getObject("image_id", UUID.class), rs.getObject("override_price_minor", Long.class),
                rs.getBoolean("active"), rs.getInt("display_order"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant(), rs.getLong("version")), parameters);
    }

    private Definition require(UUID id, boolean lock) {
        if (id == null) throw bad("Select an existing combo");
        return definitions("SELECT * FROM combo_meal WHERE id=?" + (lock ? " FOR UPDATE" : ""), id).stream()
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Combo meal not found"));
    }

    private List<ComboMealRequest.Component> components(UUID id) {
        return jdbc.query("SELECT * FROM combo_meal_component WHERE combo_id=? ORDER BY display_order", (rs, n) ->
                new ComboMealRequest.Component(rs.getObject("variation_id", UUID.class), rs.getObject("collection_id", UUID.class),
                        rs.getInt("quantity"), jdbc.query("""
                            SELECT option_id,quantity FROM combo_meal_component_option WHERE component_id=? ORDER BY option_id
                            """, (option, index) -> new ComboMealRequest.Option(option.getObject(1, UUID.class), option.getInt(2)),
                                rs.getObject("id", UUID.class)).stream().sorted(Comparator.comparing(ComboMealRequest.Option::optionId)).toList()), id);
    }

    private static void checkVersion(Definition row, Long version) {
        if (version == null) throw bad("Version is required");
        if (row.version() != version) throw conflict("Combo meal changed. Reload before saving.");
    }

    private void record(String action, UUID id, Set<String> fields) {
        var actor = SecurityContextHolder.getContext().getAuthentication();
        var changed = new TreeSet<>(fields);
        changed.add("combo:" + id);
        audit.recordChange("SETTINGS", action, changed, actor == null ? "SYSTEM" : actor.getName());
    }

    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
}
