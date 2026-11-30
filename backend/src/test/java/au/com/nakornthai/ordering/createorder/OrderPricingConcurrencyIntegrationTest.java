package au.com.nakornthai.ordering.createorder;

import static org.junit.jupiter.api.Assertions.*;
import au.com.nakornthai.menu.managecombo.ComboMealRequest;
import au.com.nakornthai.menu.managecombo.ComboMealService;
import au.com.nakornthai.restaurant.availability.RestaurantAvailabilityService;
import au.com.nakornthai.restaurant.holidays.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties={"spring.datasource.hikari.maximum-pool-size=4", "ONLINE_ORDERING_ENABLED=true", "nakorn.holiday-surcharge.enabled=true", "nakorn.combo-ordering.enabled=true",
        "nakorn.quotation.signing-key-base64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@EnabledIfEnvironmentVariable(named="DB_TEST_URL", matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OrderPricingConcurrencyIntegrationTest {
    @DynamicPropertySource static void db(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> System.getenv("DB_TEST_URL"));
        p.add("spring.datasource.username", () -> System.getenv("DB_TEST_USERNAME"));
        p.add("spring.datasource.password", () -> System.getenv("DB_TEST_PASSWORD"));
    }
    @Autowired JdbcTemplate jdbc;
    @org.springframework.test.context.bean.override.mockito.MockitoBean au.com.nakornthai.restaurant.configuration.ConfigurationHandler audit;
    @org.springframework.test.context.bean.override.mockito.MockitoBean au.com.nakornthai.notification.orderconfirmation.SendOrderConfirmationHandler notifications;
    @Autowired PlatformTransactionManager manager;
    @Autowired EntityManager em;
    @Autowired HolidayDefinitionService holidays;
    @Autowired au.com.nakornthai.menu.infrastructure.MenuAdminService menu;
    @Autowired au.com.nakornthai.restaurant.openinghours.OpeningHoursHandler scheduling;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean QuotationService quotations;
    @Autowired ComboMealService combos;
    @Autowired QuotationController quotation;
    @Autowired CreateOrderHandler orders;
    private UUID holiday, order, verification, category, item, variation, collection, combo;
    private HolidayDefinitionResponse initial;
    private LocalDate today;
    private List<CreateOrderRequest.Line> items;
    private ExecutorService workers;
    private List<Map<String,Object>> originalHours, originalClosures;
    private Map<String,Object> originalSettings;
    @BeforeAll void saveSharedState() {
        originalHours=jdbc.queryForList("SELECT * FROM restaurant_opening_hours");
        originalClosures=jdbc.queryForList("SELECT * FROM restaurant_closed_date");
        originalSettings=jdbc.queryForMap("SELECT timezone,version,updated_at FROM restaurant_settings WHERE id=1");
    }
    @AfterAll void restoreSharedState() {
        jdbc.update("DELETE FROM restaurant_opening_hours");
        for (var row:originalHours) jdbc.update("INSERT INTO restaurant_opening_hours(id,day_of_week,opens_at,closes_at,is_active,display_order,created_at,updated_at,version) VALUES (?,?,?,?,?,?,?,?,?)",row.get("id"),row.get("day_of_week"),row.get("opens_at"),row.get("closes_at"),row.get("is_active"),row.get("display_order"),row.get("created_at"),row.get("updated_at"),row.get("version"));
        jdbc.update("DELETE FROM restaurant_closed_date");
        for (var row:originalClosures) jdbc.update("INSERT INTO restaurant_closed_date(id,closed_date,reason,created_at,updated_at,version) VALUES (?,?,?,?,?,?)",row.get("id"),row.get("closed_date"),row.get("reason"),row.get("created_at"),row.get("updated_at"),row.get("version"));
        jdbc.update("UPDATE restaurant_settings SET timezone=?,version=?,updated_at=? WHERE id=1",originalSettings.get("timezone"),originalSettings.get("version"),originalSettings.get("updated_at"));
    }
    private TransactionTemplate tx() {
        var t = new TransactionTemplate(manager);
        t.setTimeout(20);
        return t;
    }
    @BeforeEach void fixture() {
        workers=Executors.newFixedThreadPool(2);
        var settings=scheduling.read().settings();
        if (!settings.getTimezone().equals("Australia/Melbourne")) scheduling.saveSettings(new au.com.nakornthai.restaurant.openinghours.OpeningHoursRequest.Settings("Australia/Melbourne",settings.getVersion()));
        jdbc.update("DELETE FROM restaurant_closed_date");
        jdbc.update("DELETE FROM restaurant_opening_hours");
        for (int day=1; day<=7; day++) {
            jdbc.update("INSERT INTO restaurant_opening_hours(id,day_of_week,opens_at,closes_at) VALUES (?,?,'00:00','12:00')",UUID.randomUUID(),day);
            jdbc.update("INSERT INTO restaurant_opening_hours(id,day_of_week,opens_at,closes_at) VALUES (?,?,'12:00','00:00')",UUID.randomUUID(),day);
        }
        category=UUID.randomUUID(); item=UUID.randomUUID(); variation=UUID.randomUUID(); collection=UUID.randomUUID();
        jdbc.update("INSERT INTO menu_category(id,name,slug) VALUES (?,'Concurrent',?)",category,"concurrent-"+category);
        jdbc.update("INSERT INTO menu_item(id,category_id,name,slug,description,status) VALUES (?,?,'Curry',?,'Fresh','PUBLISHED')",item,category,"concurrent-"+item);
        jdbc.update("INSERT INTO menu_item_variation(id,menu_item_id,name,price_minor,is_default) VALUES (?,?,'Standard',8550,true)",variation,item);
        jdbc.update("INSERT INTO menu_collection(id,name,slug,status) VALUES (?,'Concurrent',?,'PUBLISHED')",collection,"concurrent-"+collection);
        jdbc.update("INSERT INTO menu_collection_item(collection_id,menu_item_id) VALUES (?,?)",collection,item);
        combo=UUID.randomUUID();
        jdbc.update("""
                INSERT INTO combo_meal(id,name,override_price_minor,active,display_order,created_at,updated_at)
                VALUES (?,'Concurrent Combo',8550,true,0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, combo);
        jdbc.update("INSERT INTO combo_meal_component VALUES (?,?,?,?,?,2,0)", UUID.randomUUID(), combo,
                item, variation, collection);
        today=LocalDate.now(ZoneId.of("Australia/Melbourne"));
        initial=holidays.save(null,new HolidayDefinitionRequest("Concurrent "+UUID.randomUUID(),today.minusDays(1),today.plusDays(1),HolidayRecurrence.ONE_TIME,null,true,null,new BigDecimal("15.00")));
        holiday=initial.id(); order=UUID.randomUUID(); verification=UUID.randomUUID();
        jdbc.update("INSERT INTO contact_verification(id,channel,destination_hash,created_at,expires_at,verified_at) VALUES (?,'SMS',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP+INTERVAL '10 minutes',CURRENT_TIMESTAMP)",verification,au.com.nakornthai.notification.domain.ContactDestination.hash("SMS:+61400000000"));
        items=List.of(new CreateOrderRequest.Line(variation,1,8550,collection,List.of()));
    }
    @AfterEach void cleanup() {
        workers.shutdownNow();
        try { assertTrue(workers.awaitTermination(10,TimeUnit.SECONDS)); } catch (InterruptedException e) { Thread.currentThread().interrupt(); fail(e); }
        if (holiday != null) {
            var row=holidays.list().stream().filter(h->h.id().equals(holiday)).findFirst();
            row.ifPresent(h->holidays.remove(holiday,h.version()));
        }
        if (verification != null) jdbc.update("DELETE FROM contact_verification WHERE id=?",verification);
        if (order != null) {
            jdbc.update("DELETE FROM restaurant_order_event WHERE order_id=?",order);
            jdbc.update("DELETE FROM restaurant_order_item WHERE order_id=?",order);
            jdbc.update("DELETE FROM restaurant_order WHERE id=?",order);
        }
        if (combo != null) jdbc.update("DELETE FROM combo_meal WHERE id=?", combo);
        if (item != null) {
            jdbc.update("DELETE FROM menu_collection_item WHERE menu_item_id=?",item);
            jdbc.update("DELETE FROM menu_item_variation WHERE menu_item_id=?",item);
            jdbc.update("DELETE FROM menu_item WHERE id=?",item);
        }
        if (collection != null) jdbc.update("DELETE FROM menu_collection WHERE id=?",collection);
        if (category != null) jdbc.update("DELETE FROM menu_category WHERE id=?",category);
    }
    private CreateOrderRequest quoted() {
        var quote=quotation.quote(new QuotationController.Request(items)).getBody();
        assertNotNull(quote);
        assertEquals(8550,quote.financialSnapshot().baseTotalMinor());
        assertEquals(1283,quote.financialSnapshot().holidaySurchargeMinor());
        assertEquals(9833,quote.totalMinor());
        return new CreateOrderRequest(order,"a".repeat(64),"Test","0400000000","",items,null,null,verification,quote.quotationToken());
    }
    private void updateConfiguration(String change) {
        if (change.startsWith("COMBO")) {
            int quantity = change.equals("COMBO_QUANTITY") ? 3 : 2;
            long price = change.equals("COMBO_OVERRIDE") ? 8000 : 8550;
            combos.save(combo, new ComboMealRequest(combo, "Concurrent Combo", "", null, price, true, 0, 0L,
                    List.of(new ComboMealRequest.Component(variation, collection, quantity, List.of()))));
        } else if (change.startsWith("HOLIDAY")) {
            boolean deactivate=change.equals("HOLIDAY_ACTIVE");
            holidays.save(holiday,new HolidayDefinitionRequest(initial.name(),initial.startDate(),initial.endDate(),
                    initial.recurrence(),initial.notes(),!deactivate,initial.version(),new BigDecimal(deactivate ? "15.00" : "20.00")));
        } else if (change.equals("TIMEZONE")) {
            var now=Instant.now();
            String zone=now.atZone(ZoneId.of("Pacific/Kiritimati")).toLocalDate().equals(today) ? "America/Adak" : "Pacific/Kiritimati";
            var settings=scheduling.read().settings();
            scheduling.saveSettings(new au.com.nakornthai.restaurant.openinghours.OpeningHoursRequest.Settings(zone,settings.getVersion()));
        } else if (change.equals("SCHEDULE")) {
            var windows=scheduling.read().hours().stream().filter(w -> w.getDayOfWeek()==today.getDayOfWeek().getValue()).toList();
            for (var w : windows) scheduling.saveWindow(w.getId(),new au.com.nakornthai.restaurant.openinghours.OpeningHoursRequest.Window(w.getDayOfWeek(),w.getOpensAt(),w.getClosesAt(),false,w.getDisplayOrder(),w.getVersion()));
        } else {
            var price=new BigDecimal(change.equals("MENU_PRICE") ? "90.00" : "85.50");
            var request=new au.com.nakornthai.menu.createitem.CreateMenuItemRequest("Curry","concurrent-"+item,
                    "Fresh",category,"PUBLISHED",!change.equals("MENU_ACTIVE"),0,Set.of(collection),0L,
                    List.of(new au.com.nakornthai.menu.createitem.CreateMenuItemRequest.Price(variation,price)));
            menu.update(item,request);
        }
    }
    private void selectCombo(String change) {
        if (change.startsWith("COMBO"))
            items = List.of(new CreateOrderRequest.Line(null, 1, null, null, List.of(), combo));
    }

    @Test void rollbackRemovesOrderEventAndVerificationConsumption() throws Exception {
        var request=quoted();
        var response=workers.submit(() -> tx().execute(status -> {
            var result=orders.handle(request);
            status.setRollbackOnly();
            return result;
        })).get(15,TimeUnit.SECONDS);
        assertEquals(9833,response.totalMinor());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM restaurant_order WHERE id=?",Integer.class,order));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM restaurant_order_event WHERE order_id=?",Integer.class,order));
        assertNull(jdbc.queryForObject("SELECT consumed_order_id FROM contact_verification WHERE id=?",UUID.class,verification));
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"HOLIDAY_RATE", "HOLIDAY_ACTIVE", "MENU_PRICE", "MENU_ACTIVE", "TIMEZONE", "SCHEDULE", "COMBO_QUANTITY", "COMBO_OVERRIDE"})
    void committedChangeRejectsOldQuoteWithoutSideEffects(String change) throws Exception {
        selectCombo(change);
        var request=quoted();
        workers.submit(() -> updateConfiguration(change)).get(15,TimeUnit.SECONDS);
        var failure=workers.submit(() -> assertThrows(RuntimeException.class,()->orders.handle(request))).get(15,TimeUnit.SECONDS);
        if (change.equals("SCHEDULE")) assertInstanceOf(au.com.nakornthai.restaurant.domain.RestaurantClosedException.class,failure);
        else assertEquals("QUOTATION_STALE",assertInstanceOf(QuotationException.class,failure).code());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM restaurant_order WHERE id=?",Integer.class,order));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM restaurant_order_event WHERE order_id=?",Integer.class,order));
        assertNull(jdbc.queryForObject("SELECT consumed_order_id FROM contact_verification WHERE id=?",UUID.class,verification));
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"HOLIDAY_RATE", "HOLIDAY_ACTIVE", "MENU_PRICE", "MENU_ACTIVE", "TIMEZONE", "SCHEDULE", "COMBO_QUANTITY", "COMBO_OVERRIDE"})
    void checkoutLocksBlockChangeAndPreserveConfirmedSnapshot(String change) throws Exception {
        selectCombo(change);
        var request=quoted();
        var held=new CountDownLatch(1); var release=new CountDownLatch(1); var adminStarted=new CountDownLatch(1);
        var checkoutPid=new AtomicInteger(); var adminPid=new AtomicInteger();
        try {
            org.mockito.Mockito.doAnswer(invocation -> {
                held.countDown();
                if (!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("checkout release timeout");
                return invocation.callRealMethod();
            }).when(quotations).verify(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any());
            var checkout=workers.submit(() -> tx().execute(status -> {
                checkoutPid.set(jdbc.queryForObject("select pg_backend_pid()",Integer.class));
                return orders.handle(request);
            }));
            assertTrue(held.await(10,TimeUnit.SECONDS));
            var admin=workers.submit(() -> tx().execute(status -> {
                adminPid.set(jdbc.queryForObject("select pg_backend_pid()",Integer.class));
                adminStarted.countDown(); updateConfiguration(change); return null;
            }));
            assertTrue(adminStarted.await(10,TimeUnit.SECONDS));
            assertNotEquals(checkoutPid.get(),adminPid.get());
            if (admin.isDone()) admin.get(1,TimeUnit.SECONDS);
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
            boolean blocked=false;
            while (System.nanoTime()<deadline && !blocked) {
                blocked=Boolean.TRUE.equals(jdbc.queryForObject("SELECT ? = ANY(pg_blocking_pids(?))",Boolean.class,checkoutPid.get(),adminPid.get()));
                if (!blocked) TimeUnit.MILLISECONDS.sleep(20);
            }
            assertTrue(blocked,"administrator must wait for checkout transaction");
            release.countDown();
            assertEquals(9833,checkout.get(15,TimeUnit.SECONDS).totalMinor());
            admin.get(15,TimeUnit.SECONDS);
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM restaurant_order WHERE id=?",Integer.class,order));
            var financial=jdbc.queryForMap("SELECT base_total_minor,holiday_surcharge_percentage,holiday_surcharge_minor,total_minor FROM restaurant_order WHERE id=?",order);
            assertEquals(8550L,((Number)financial.get("base_total_minor")).longValue());
            assertEquals(0,new BigDecimal("15.00").compareTo((BigDecimal)financial.get("holiday_surcharge_percentage")));
            assertEquals(1283L,((Number)financial.get("holiday_surcharge_minor")).longValue());
            assertEquals(9833L,((Number)financial.get("total_minor")).longValue());
            if (change.startsWith("COMBO")) {
                assertEquals(2, jdbc.queryForObject("""
                        SELECT (combo_lines->0->'components'->0->>'quantity')::int FROM restaurant_order WHERE id=?
                        """, Integer.class, order));
                assertEquals(8550L, jdbc.queryForObject("""
                        SELECT (combo_lines->0->>'unitPriceMinor')::bigint FROM restaurant_order WHERE id=?
                        """, Long.class, order));
                assertEquals(9833L, orders.handle(request).totalMinor());
            }
            var updated=holidays.list().stream().filter(h->h.id().equals(holiday)).findFirst().orElseThrow();
            assertEquals(!change.equals("HOLIDAY_ACTIVE"),updated.active());
            assertEquals(0,new BigDecimal(change.equals("HOLIDAY_RATE") ? "20.00" : "15.00").compareTo(updated.surchargePercentage()));
            if (change.equals("MENU_PRICE")) assertEquals(9000L,jdbc.queryForObject("SELECT price_minor FROM menu_item_variation WHERE id=?",Long.class,variation));
            if (change.equals("MENU_ACTIVE")) assertFalse(jdbc.queryForObject("SELECT is_available FROM menu_item WHERE id=?",Boolean.class,item));
            if (change.equals("TIMEZONE")) assertNotEquals("Australia/Melbourne",scheduling.read().settings().getTimezone());
            if (change.equals("SCHEDULE")) assertTrue(scheduling.read().hours().stream().filter(w -> w.getDayOfWeek()==today.getDayOfWeek().getValue()).noneMatch(w -> w.isActive()));
        } finally { release.countDown(); }
    }
}
