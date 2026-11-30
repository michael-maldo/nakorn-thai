package au.com.nakornthai.menu.managecombo;

import java.util.*;
import java.util.concurrent.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "DB_TEST_URL", matches = ".+")
class ComboMealIntegrationTest {
    static final String ROOT = "/api/staff/menu/combos";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired jakarta.persistence.EntityManager em;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ComboMealService combos;
    @Autowired au.com.nakornthai.menu.configuremenu.MenuConfigurationHandler menu;
    UUID collection, combo;
    final List<UUID> items = new ArrayList<>();
    final List<UUID> variations = new ArrayList<>();

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("DB_TEST_URL"));
        properties.add("spring.datasource.username", () -> System.getenv("DB_TEST_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("DB_TEST_PASSWORD"));
    }

    @BeforeEach void seed() {
        combo = UUID.randomUUID();
        collection = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        jdbc.update("INSERT INTO menu_category(id,name,slug) VALUES (?, 'Combo menu test', ?)", category, "combo-" + category);
        jdbc.update("INSERT INTO menu_collection(id,name,slug,status) VALUES (?, 'Combo test', ?, 'PUBLISHED')", collection, "combo-" + collection);
        for (long price : List.of(1990L, 2290L, 450L, 990L)) {
            UUID item = UUID.randomUUID(), variation = UUID.randomUUID();
            items.add(item); variations.add(variation);
            jdbc.update("INSERT INTO menu_item(id,category_id,name,slug,description,status) VALUES (?,?,'Test dish',?,'','PUBLISHED')",
                    item, category, "combo-" + item);
            jdbc.update("INSERT INTO menu_item_variation(id,menu_item_id,name,price_minor,is_default) VALUES (?,?,'Standard',?,true)",
                    variation, item, price);
            jdbc.update("INSERT INTO menu_collection_item(collection_id,menu_item_id) VALUES (?,?)", collection, item);
        }
    }

    Map<String, Object> line(int index, int quantity, List<?> options) {
        return Map.of("variationId", variations.get(index), "collectionId", collection, "quantity", quantity, "options", options);
    }

    Map<String, Object> request(List<?> components, Long override, Long version, boolean active) {
        var body = new HashMap<String, Object>();
        body.put("id", combo);
        body.put("name", " Family Dinner Combo ");
        body.put("active", active);
        body.put("displayOrder", 9);
        body.put("components", components);
        body.put("version", version);
        body.put("overridePriceMinor", override);
        return body;
    }

    List<Map<String, Object>> reference() {
        return List.of(line(0, 2, List.of()), line(1, 1, List.of()), line(2, 2, List.of()), line(3, 1, List.of()));
    }

    MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
        return request.with(user("combo-admin").roles("ADMIN")).with(csrf());
    }

    MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object value) {
        return admin(request).contentType("application/json").content(json.writeValueAsString(value));
    }

    @Test void completeLifecycleRecalculatesAndPreservesConfiguredOverride() throws Exception {
        var input = request(reference(), 6990L, null, true);
        mvc.perform(body(post(ROOT + "/preview"), input)).andExpect(status().isOk())
                .andExpect(jsonPath("$.standardPriceMinor").value(8160)).andExpect(jsonPath("$.savingsPercentage").value(14.34));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM combo_meal WHERE id=?", Integer.class, combo));
        mvc.perform(body(post(ROOT), input)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.standardPriceMinor").value(8160)).andExpect(jsonPath("$.effectivePriceMinor").value(6990))
                .andExpect(jsonPath("$.savingsMinor").value(1170)).andExpect(jsonPath("$.name").value("Family Dinner Combo"))
                .andExpect(jsonPath("$.available").value(true)).andExpect(jsonPath("$.version").value(0));
        mvc.perform(body(post(ROOT), input)).andExpect(status().isConflict());
        mvc.perform(admin(get(ROOT))).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id=='" + combo + "')]").isNotEmpty());
        assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM combo_meal_component WHERE combo_id=?", Integer.class, combo));

        UUID item = items.getFirst();
        mvc.perform(body(put("/api/staff/menu/collections/" + collection + "/items/" + item),
                Map.of("displayOrder", 0, "priceOverrideMinor", 2190, "version", 0)))
                .andExpect(status().isOk());
        em.clear();
        mvc.perform(admin(get(ROOT + "/" + combo))).andExpect(status().isOk())
                .andExpect(jsonPath("$.standardPriceMinor").value(8560)).andExpect(jsonPath("$.savingsMinor").value(1570));
        mvc.perform(body(put(ROOT + "/" + combo), request(reference(), null, 0L, true))).andExpect(status().isOk())
                .andExpect(jsonPath("$.effectivePriceMinor").value(8560)).andExpect(jsonPath("$.savingsMinor").value(0));
        mvc.perform(body(put(ROOT + "/" + combo), request(reference(), null, 0L, false))).andExpect(status().isConflict());
        mvc.perform(body(put(ROOT + "/" + combo), request(reference(), null, 1L, false))).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false)).andExpect(jsonPath("$.availabilityReasons[0]").value("COMBO_INACTIVE"));
        mvc.perform(admin(delete(ROOT + "/" + combo).param("version", "2"))).andExpect(status().isNoContent());
        mvc.perform(admin(get(ROOT + "/" + combo))).andExpect(status().isNotFound());
        assertEquals(4, jdbc.queryForObject("""
                SELECT count(*) FROM configuration_audit WHERE actor='combo-admin' AND action LIKE 'COMBO_%'
                    AND changed_fields @> CAST(? AS jsonb)
                """, Integer.class, json.writeValueAsString(List.of("combo:" + combo))));
    }

    @Test void loweredPriceRetainsOverrideAndArchivalOnlyChangesAvailability() throws Exception {
        mvc.perform(body(post(ROOT), request(reference(), 6990L, null, true))).andExpect(status().isCreated());
        jdbc.update("UPDATE menu_item_variation SET price_minor=990 WHERE id=?", variations.getFirst());
        jdbc.update("UPDATE menu_item SET status='ARCHIVED' WHERE id=?", items.getFirst());
        em.clear();
        mvc.perform(admin(get(ROOT + "/" + combo))).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true)).andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.standardPriceMinor").value(6160)).andExpect(jsonPath("$.effectivePriceMinor").value(6990))
                .andExpect(jsonPath("$.savingsMinor").value(0)).andExpect(jsonPath("$.pricingWarning").isString());
        var edited = request(reference(), 6990L, 0L, true);
        edited.put("description", "Revised description");
        mvc.perform(body(put(ROOT + "/" + combo), edited)).andExpect(status().isOk());
        jdbc.update("UPDATE menu_item SET status='PUBLISHED' WHERE id=?", items.getFirst());
        em.clear();
        mvc.perform(admin(get(ROOT + "/" + combo))).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true));
        mvc.perform(admin(delete("/api/staff/menu/collections/" + collection + "/items/" + items.getFirst()).param("version", "0")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Family Dinner Combo")));
        mvc.perform(admin(get(ROOT + "/" + combo))).andExpect(status().isOk());
    }

    @Test void invalidRequestsAreRejectedAndDuplicatesNormalize() throws Exception {
        mvc.perform(body(post(ROOT), request(List.of(), null, null, true))).andExpect(status().isBadRequest());
        mvc.perform(body(post(ROOT), request(List.of(line(0, 0, List.of())), null, null, true))).andExpect(status().isBadRequest());
        mvc.perform(body(post(ROOT), request(reference(), 8161L, null, true))).andExpect(status().isBadRequest());
        mvc.perform(body(post(ROOT), request(reference(), -1L, null, true))).andExpect(status().isBadRequest());
        var precision = request(reference(), null, null, true);
        precision.put("overridePriceMinor", new java.math.BigDecimal("6990.01"));
        mvc.perform(body(post(ROOT), precision)).andExpect(status().isBadRequest());
        mvc.perform(body(post(ROOT), request(List.of(line(0, 20, List.of()), line(0, 1, List.of())), null, null, true)))
                .andExpect(status().isBadRequest());
        var invalid = new HashMap<>(line(0, 1, List.of()));
        invalid.put("collectionId", UUID.randomUUID());
        mvc.perform(body(post(ROOT), request(List.of(invalid), null, null, true))).andExpect(status().isBadRequest());
        invalid.put("variationId", UUID.randomUUID());
        mvc.perform(body(post(ROOT), request(List.of(invalid), null, null, true))).andExpect(status().isBadRequest());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM combo_meal WHERE id=?", Integer.class, combo));
        mvc.perform(body(post(ROOT), request(List.of(line(0, 1, List.of()), line(0, 2, List.of())), null, null, true)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.components.length()").value(1))
                .andExpect(jsonPath("$.components[0].quantity").value(3)).andExpect(jsonPath("$.standardPriceMinor").value(5970));
    }

    @Test void requiredFixedOptionsUseItemSpecificPricesAndCannotBeRemoved() throws Exception {
        UUID group = UUID.randomUUID(), option = UUID.randomUUID();
        jdbc.update("INSERT INTO menu_option_group(id,code,name,selection_type) VALUES (?,?,'Protein','SINGLE')", group, "c-" + group);
        jdbc.update("INSERT INTO menu_option(id,option_group_id,code,name) VALUES (?,?,?,'Chicken')", option, group, "c-" + option);
        jdbc.update("INSERT INTO menu_item_option_group(menu_item_id,option_group_id,min_selections,max_selections) VALUES (?,?,1,1)", items.getFirst(), group);
        jdbc.update("INSERT INTO menu_item_option_price VALUES (?,?,?,?)", items.getFirst(), group, option, 300);
        mvc.perform(body(post(ROOT), request(reference(), null, null, true))).andExpect(status().isBadRequest());
        mvc.perform(body(post(ROOT), request(List.of(line(0, 2, List.of(Map.of("optionId", option, "quantity", 1)))), null, null, true)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.standardPriceMinor").value(4580))
                .andExpect(jsonPath("$.components[0].fixedOptions[0].optionName").value("Chicken"));
        mvc.perform(admin(delete("/api/staff/menu/items/" + items.getFirst() + "/option-groups/" + group).param("version", "0")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("combo")));
        mvc.perform(body(put("/api/staff/menu/items/" + items.getFirst() + "/option-groups/" + group),
                Map.of("minSelections", 1, "maxSelections", 1, "displayOrder", 0, "version", 0, "groupVersion", 0,
                        "prices", List.of(Map.of("optionId", option, "priceDeltaMinor", 500)))))
                .andExpect(status().isOk());
        em.clear();
        mvc.perform(admin(get(ROOT + "/" + combo))).andExpect(status().isOk()).andExpect(jsonPath("$.standardPriceMinor").value(4980));
    }

    @Test void adminAndCsrfAreRequiredAndPublicCatalogueExcludesCombos() throws Exception {
        mvc.perform(get(ROOT)).andExpect(status().isUnauthorized());
        mvc.perform(get(ROOT).with(user("foh").roles("FOH"))).andExpect(status().isForbidden());
        mvc.perform(post(ROOT).with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(admin(get(ROOT + "/components"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.variationId=='" + variations.getFirst() + "')]").isNotEmpty());
        mvc.perform(body(post(ROOT), request(reference(), null, null, true))).andExpect(status().isCreated());
        var response = mvc.perform(get("/api/menu/collections/combo-" + collection + "/items")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode publicMenu = json.readTree(response);
        assertTrue(publicMenu.has("items"));
        assertFalse(response.contains(combo.toString()) || response.contains("Family Dinner Combo"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void competingCatalogueWritesSerializeWithPreviewAndDependencyChecks() throws Exception {
        var tx = new TransactionTemplate(transactions);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var request = json.convertValue(request(reference(), null, null, true), ComboMealRequest.class);
            var priceChanged = new CountDownLatch(1);
            var publishPrice = new CountDownLatch(1);
            var menuWriter = workers.submit(() -> tx.executeWithoutResult(state -> {
                catalogueWriteLock();
                jdbc.update("UPDATE menu_collection_item SET price_override_minor=2190 WHERE collection_id=? AND menu_item_id=?",
                        collection, items.getFirst());
                priceChanged.countDown();
                await(publishPrice);
            }));
            Future<ComboMealService.View> preview;
            var readerStarted = new CountDownLatch(1);
            try {
                await(priceChanged);
                preview = workers.submit(() -> {
                    readerStarted.countDown();
                    return combos.preview(request);
                });
                await(readerStarted);
                assertThrows(TimeoutException.class, () -> preview.get(300, TimeUnit.MILLISECONDS));
            } finally { publishPrice.countDown(); }
            menuWriter.get(12, TimeUnit.SECONDS);
            assertEquals(8560L, preview.get(12, TimeUnit.SECONDS).standardPriceMinor());

            var created = new CountDownLatch(1);
            var publishCombo = new CountDownLatch(1);
            var creator = workers.submit(() -> tx.executeWithoutResult(state -> {
                combos.save(null, request);
                created.countDown();
                await(publishCombo);
            }));
            Future<?> removal;
            var removalStarted = new CountDownLatch(1);
            try {
                await(created);
                removal = workers.submit(() -> {
                    removalStarted.countDown();
                    var failure = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                            () -> menu.deleteMembership(collection, items.getFirst(), 0L));
                    assertEquals(409, failure.getStatusCode().value());
                    assertTrue(failure.getReason().contains("combo"));
                });
                await(removalStarted);
                assertThrows(TimeoutException.class, () -> removal.get(300, TimeUnit.MILLISECONDS));
            } finally { publishCombo.countDown(); }
            creator.get(12, TimeUnit.SECONDS);
            removal.get(12, TimeUnit.SECONDS);
            assertEquals(8560L, combos.get(combo).standardPriceMinor());
        } finally { cleanCommittedFixture(); }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rollingBackTheSaveAlsoRollsBackComponentsAndAudit() {
        try {
            var tx = new TransactionTemplate(transactions);
            tx.executeWithoutResult(state -> {
                try {
                    mvc.perform(body(post(ROOT), request(reference(), 6990L, null, true))).andExpect(status().isCreated());
                    assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM combo_meal_component WHERE combo_id=?", Integer.class, combo));
                    state.setRollbackOnly();
                } catch (Exception error) { throw new IllegalStateException(error); }
            });
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM combo_meal WHERE id=?", Integer.class, combo));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM configuration_audit WHERE changed_fields @> CAST(? AS jsonb)",
                    Integer.class, json.writeValueAsString(List.of("combo:" + combo))));
        } finally { cleanCommittedFixture(); }
    }

    private void catalogueWriteLock() {
        jdbc.query("SELECT pg_advisory_xact_lock(193576483, 1)", rs -> { });
    }

    private static void await(CountDownLatch latch) {
        try { assertTrue(latch.await(15, TimeUnit.SECONDS), "Concurrent transaction did not reach its checkpoint"); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new IllegalStateException(error); }
    }

    private void cleanCommittedFixture() {
        jdbc.update("DELETE FROM configuration_audit WHERE changed_fields @> CAST(? AS jsonb)",
                json.writeValueAsString(List.of("combo:" + combo)));
        jdbc.update("DELETE FROM combo_meal WHERE id=?", combo);
        jdbc.update("DELETE FROM menu_collection WHERE id=?", collection);
        UUID category = jdbc.queryForObject("SELECT category_id FROM menu_item WHERE id=?", UUID.class, items.getFirst());
        for (UUID variation : variations) jdbc.update("DELETE FROM menu_item_variation WHERE id=?", variation);
        for (UUID item : items) jdbc.update("DELETE FROM menu_item WHERE id=?", item);
        jdbc.update("DELETE FROM menu_category WHERE id=?", category);
    }

    @Test void checkedArithmeticRejectsExtremeComponentAndCombinedTotals() throws Exception {
        jdbc.update("UPDATE menu_item_variation SET price_minor=? WHERE id=?", Long.MAX_VALUE, variations.getFirst());
        mvc.perform(body(post(ROOT), request(reference(), null, null, true))).andExpect(status().isBadRequest());
        mvc.perform(body(post(ROOT), request(List.of(line(0, 1, List.of()), line(1, 1, List.of())), null, null, true)))
                .andExpect(status().isBadRequest());
    }
}
