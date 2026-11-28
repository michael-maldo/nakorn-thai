package au.com.nakornthai.ordering.createorder;

import au.com.nakornthai.menu.infrastructure.*;
import au.com.nakornthai.ordering.infrastructure.OrderJpaEntity;
import au.com.nakornthai.restaurant.domain.RestaurantSchedule;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderPricingServiceTest {
    final EntityManager em = mock(EntityManager.class, RETURNS_DEEP_STUBS);
    final OrderPricingService pricing = new OrderPricingService(em);
    final Instant instant = Instant.parse("2026-09-07T08:00:00Z");
    final RestaurantSchedule schedule = new RestaurantSchedule(ZoneId.of("Australia/Melbourne"), List.of(), Set.of());
    MenuCollectionJpaEntity collection;
    MenuItemJpaEntity item;
    MenuItemVariationJpaEntity variation;
    MenuCollectionItemJpaEntity membership;
    MenuOptionJpaEntity option;
    <T extends MenuUuidJpaEntity> T identified(T entity) throws Exception {
        var field = MenuUuidJpaEntity.class.getDeclaredField("id");
        field.setAccessible(true); field.set(entity, UUID.randomUUID()); return entity;
    }
    @BeforeEach void setup() throws Exception {
        collection = identified(new MenuCollectionJpaEntity());
        collection.setName("Lunch"); collection.setSlug("lunch"); collection.setStatus("PUBLISHED");
        var category = identified(new MenuCategoryJpaEntity()); category.setActive(true);
        item = identified(new MenuItemJpaEntity()); item.setName("Curry"); item.setStatus("PUBLISHED"); item.setCategory(category);
        variation = identified(new MenuItemVariationJpaEntity()); variation.setName("Regular");
        variation.setMenuItem(item); variation.setPriceMinor(2490L); variation.setDefaultVariation(true);
        membership = new MenuCollectionItemJpaEntity(); membership.setMenuItem(item); membership.setCollection(collection);
        membership.setPriceOverrideMinor(2000L);
        var group = identified(new MenuOptionGroupJpaEntity()); group.setName("Protein"); group.setSelectionType("MULTIPLE");
        option = identified(new MenuOptionJpaEntity()); option.setName("Prawns"); option.setOptionGroup(group); group.getOptions().add(option);
        var assignment = new MenuItemOptionGroupJpaEntity(); assignment.setMenuItem(item); assignment.setOptionGroup(group);
        assignment.setMinSelections(0); assignment.setMaxSelections(3); assignment.getOptionPrices().put(option.getId(), 600L);
        item.getOptionGroups().add(assignment);
        when(em.find(MenuItemVariationJpaEntity.class, variation.getId())).thenReturn(variation);
        when(em.find(MenuCollectionItemJpaEntity.class, new MenuAssociationId(collection.getId(), item.getId()))).thenReturn(membership);
    }
    CreateOrderRequest.Line line(int quantity, long expected, int options) {
        var selected = options == 0 ? List.<CreateOrderRequest.SelectedOption>of() :
            List.of(new CreateOrderRequest.SelectedOption(option.getId(), options));
        return new CreateOrderRequest.Line(variation.getId(), quantity, expected, collection.getId(), selected);
    }
    @Test void pricesMultipleLinesAndBuildsTransientSnapshots() {
        var order = new OrderJpaEntity();
        var result = pricing.price(order, List.of(line(2, 3200, 2), line(1, 2000, 0)), instant, schedule);
        assertEquals(8400, result.totalMinor()); assertEquals(2, result.items().size());
        var selected = result.items().stream().filter(row -> !row.getSelectedOptions().isEmpty()).findFirst().orElseThrow();
        assertSame(order, selected.getOrder()); assertEquals(2, selected.getQuantity());
        assertEquals(2490L, selected.getVariationBasePriceMinor()); assertEquals(2000L, selected.getCollectionPriceOverrideMinor());
        assertEquals(3200, selected.getUnitPriceMinor()); assertEquals("Lunch", selected.getCollectionName());
        assertEquals(2, selected.getSelectedOptions().getFirst().getQuantity());
        assertSame(selected, selected.getSelectedOptions().getFirst().getOrderItem());
        verify(em, never()).persist(any()); verify(em, never()).flush();
    }
    @Test void rejectsDuplicatesAndChangedPrice() {
        assertEquals(400, assertThrows(ResponseStatusException.class,
            () -> pricing.price(new OrderJpaEntity(), List.of(line(1, 2000, 0), line(1, 2000, 0)), instant, schedule)).getStatusCode().value());
        assertEquals(409, assertThrows(ResponseStatusException.class,
            () -> pricing.price(new OrderJpaEntity(), List.of(line(1, 1999, 0)), instant, schedule)).getStatusCode().value());
    }
    @Test void rejectsMissingMembershipUnavailableItemAndCollection() {
        when(em.find(MenuCollectionItemJpaEntity.class, new MenuAssociationId(collection.getId(), item.getId()))).thenReturn(null);
        assertEquals(409, assertThrows(ResponseStatusException.class,
            () -> pricing.price(new OrderJpaEntity(), List.of(line(1, 2000, 0)), instant, schedule)).getStatusCode().value());
        when(em.find(MenuCollectionItemJpaEntity.class, new MenuAssociationId(collection.getId(), item.getId()))).thenReturn(membership);
        variation.setAvailable(false);
        assertEquals(409, assertThrows(ResponseStatusException.class,
            () -> pricing.price(new OrderJpaEntity(), List.of(line(1, 2000, 0)), instant, schedule)).getStatusCode().value());
        variation.setAvailable(true); collection.setActive(false);
        assertEquals(409, assertThrows(ResponseStatusException.class,
            () -> pricing.price(new OrderJpaEntity(), List.of(line(1, 2000, 0)), instant, schedule)).getStatusCode().value());
    }
    @Test void rejectsOverflowAndMissingCollection() {
        membership.setPriceOverrideMinor(Long.MAX_VALUE);
        assertEquals(400, assertThrows(ResponseStatusException.class,
            () -> pricing.price(new OrderJpaEntity(), List.of(line(2, Long.MAX_VALUE, 0)), instant, schedule)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
            () -> pricing.price(new OrderJpaEntity(), List.of(new CreateOrderRequest.Line(variation.getId(), 1, 0)), instant, schedule)).getStatusCode().value());
    }
}
