package au.com.nakornthai.ordering.createorder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import au.com.nakornthai.ordering.trackorder.OrderViewTokens;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"ONLINE_ORDERING_ENABLED=true", "nakorn.combo-ordering.enabled=true",
        "nakorn.holiday-surcharge.enabled=true", "ORDER_PHONE_VERIFICATION_REQUIRED=false",
        "nakorn.quotation.signing-key-base64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "NAKORN_CREDENTIAL_MASTER_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "DB_TEST_URL", matches = ".+")
class ComboOrderingIntegrationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        QuotationIntegrationTest.database(properties);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;
    @Autowired OrderViewTokens viewTokens;

    @Test void pricedMixedOrderRejectsChangedContentsAndReplaysAfterDeletion() throws Exception {
        jdbc.update("DELETE FROM restaurant_closed_date");
        jdbc.update("DELETE FROM restaurant_opening_hours");
        for (int day = 1; day <= 7; day++) {
            jdbc.update("INSERT INTO restaurant_opening_hours(id,day_of_week,opens_at,closes_at) VALUES (?,?,'00:00','12:00')",
                    UUID.randomUUID(), day);
            jdbc.update("INSERT INTO restaurant_opening_hours(id,day_of_week,opens_at,closes_at) VALUES (?,?,'12:00','00:00')",
                    UUID.randomUUID(), day);
        }
        jdbc.update("""
            INSERT INTO restaurant_holiday_definition(id,name,start_date,end_date,recurrence,surcharge_percentage)
            VALUES (?,'Combo test holiday',CURRENT_DATE-1,CURRENT_DATE+1,'ONE_TIME',15.00)
            """, UUID.randomUUID());
        UUID category = UUID.randomUUID(), collection = UUID.randomUUID(), combo = UUID.randomUUID();
        jdbc.update("INSERT INTO menu_category(id,name,slug) VALUES (?,'Combo test',?)", category, "combo-" + category);
        jdbc.update("INSERT INTO menu_collection(id,name,slug,status) VALUES (?,'Combo test',?,'PUBLISHED')",
                collection, "combo-" + collection);
        jdbc.update("""
            INSERT INTO combo_meal(id,name,override_price_minor,active,display_order,created_at,updated_at)
            VALUES (?,'Family Dinner Combo',6990,true,0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
            """, combo);
        int[] prices = {1990, 2290, 450, 990, 1590};
        int[] quantities = {2, 1, 2, 1};
        String[] names = {"Pad Thai Chicken", "Green Curry Chicken", "Steamed Rice", "Spring Rolls", "Ordinary dish"};
        UUID firstComponent = UUID.randomUUID(), ordinaryVariation = UUID.randomUUID();
        for (int index = 0; index < prices.length; index++) {
            UUID dish = UUID.randomUUID(), variation = index == 4 ? ordinaryVariation : UUID.randomUUID();
            jdbc.update("INSERT INTO menu_item(id,category_id,name,slug,description,status) VALUES (?,?,?,?,'Test','PUBLISHED')",
                    dish, category, names[index], "combo-" + dish);
            jdbc.update("INSERT INTO menu_item_variation(id,menu_item_id,name,price_minor,is_default) VALUES (?,?,'Standard',?,true)",
                    variation, dish, prices[index]);
            jdbc.update("INSERT INTO menu_collection_item(collection_id,menu_item_id) VALUES (?,?)", collection, dish);
            if (index < quantities.length)
                jdbc.update("INSERT INTO combo_meal_component VALUES (?,?,?,?,?,?,?)",
                        index == 0 ? firstComponent : UUID.randomUUID(), combo, dish, variation, collection, quantities[index], index);
        }
        mvc.perform(get("/api/menu/combos")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].line.standardUnitPriceMinor").value(8160))
                .andExpect(jsonPath("$[0].savingsPercentage").value(14.34));
        verifyCatalogueAvailability(combo);
        verifyExpandedLimits(combo);
        UUID group = UUID.randomUUID(), option = UUID.randomUUID(), alternate = UUID.randomUUID();
        UUID optionDish = jdbc.queryForObject("SELECT menu_item_id FROM combo_meal_component WHERE id=?",
                UUID.class, firstComponent);
        jdbc.update("INSERT INTO menu_option_group(id,code,name,selection_type) VALUES (?,?,'Protein','SINGLE')",
                group, "combo-" + group);
        jdbc.update("INSERT INTO menu_item_option_group(menu_item_id,option_group_id,min_selections,max_selections) VALUES (?,?,1,1)",
                optionDish, group);
        for (UUID choice : java.util.List.of(option, alternate)) {
            jdbc.update("INSERT INTO menu_option(id,option_group_id,code,name) VALUES (?,?,?,?)",
                    choice, group, "combo-" + choice, choice.equals(option) ? "Chicken" : "Tofu");
            jdbc.update("INSERT INTO menu_item_option_price VALUES (?,?,?,0)", optionDish, group, choice);
        }
        jdbc.update("INSERT INTO combo_meal_component_option VALUES (?,?,?,?,1)", firstComponent, optionDish, group, option);
        em.clear();
        UUID request = UUID.randomUUID(), verification = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO contact_verification(id,channel,destination_hash,created_at,expires_at,verified_at)
            VALUES (?,'SMS',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP+INTERVAL '10 minutes',CURRENT_TIMESTAMP)
            """, verification, au.com.nakornthai.notification.domain.ContactDestination.hash("SMS:+61400000000"));
        String comboLine = """
            {"comboId":"%s","quantity":1}
            """.formatted(combo).strip();
        String mixed = """
            [%s,{"variationId":"%s","collectionId":"%s","quantity":1,"expectedUnitPriceMinor":1590}]
            """.formatted(comboLine, ordinaryVariation, collection).strip();
        jdbc.update("UPDATE combo_meal SET override_price_minor=NULL WHERE id=?", combo);
        mvc.perform(get("/api/menu/combos")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].line.unitPriceMinor").value(8160))
                .andExpect(jsonPath("$[0].line.savingsMinor").value(0));
        jdbc.update("UPDATE combo_meal SET override_price_minor=6990 WHERE id=?", combo);
        jdbc.update("UPDATE menu_item_variation SET price_minor=2190 WHERE id=(SELECT variation_id FROM combo_meal_component WHERE id=?)",
                firstComponent);
        em.clear();
        mvc.perform(get("/api/menu/combos")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].line.standardUnitPriceMinor").value(8560))
                .andExpect(jsonPath("$[0].line.unitPriceMinor").value(6990))
                .andExpect(jsonPath("$[0].line.savingsMinor").value(1570));
        jdbc.update("UPDATE menu_item_variation SET price_minor=1990 WHERE id=(SELECT variation_id FROM combo_meal_component WHERE id=?)",
                firstComponent);
        em.clear();
        jdbc.update("UPDATE combo_meal SET override_price_minor=9000 WHERE id=?", combo);
        mvc.perform(get("/api/menu/combos")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].line.unitPriceMinor").value(9000))
                .andExpect(jsonPath("$[0].line.savingsMinor").value(0));
        jdbc.update("UPDATE combo_meal SET override_price_minor=6990 WHERE id=?", combo);
        String quote = quote(mixed, 9867, 1287);
        quote("[" + comboLine + "]", 8039, 1049);
        quote("[" + comboLine.replace(":1}", ":2}") + "]", 16077, 2097);
        String base = """
            {"requestId":"%s","trackingToken":"%s","customerName":"Combo Test","phone":"0400000000",
             "notes":"","phoneVerificationId":"%s","items":%s
            """.formatted(request, "b".repeat(64), verification, mixed).strip();
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(base + "}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_REQUIRED"));
        mvc.perform(post("/api/orders/quote").with(csrf()).contentType("application/json").content(
                "{\"items\":[" + comboLine.replace("}", ",\"components\":[]}") + "]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json")
                        .content(base + ",\"quotationToken\":\"invalid\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_INVALID"));
        mvc.perform(post("/api/orders/quote").with(csrf()).contentType("application/json").content(
                "{\"items\":[" + comboLine.replace(":1}", ":21}") + "]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/orders/quote").with(csrf()).contentType("application/json").content(
                "{\"items\":[" + comboLine.replace("}", ",\"expectedUnitPriceMinor\":6990}") + "]}"))
                .andExpect(status().isBadRequest());
        String expired = new QuotationTokens(new byte[32],
                java.time.Clock.offset(java.time.Clock.systemUTC(), java.time.Duration.ofMinutes(-10)),
                java.time.Duration.ofMinutes(5)).issue(java.util.HexFormat.of().parseHex(quote.split("\\.")[3])).token();
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json")
                        .content(base + ",\"quotationToken\":\"" + expired + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_EXPIRED"));
        String accepted = base + ",\"quotationToken\":\"" + quote + "\"}";
        jdbc.update("UPDATE menu_item SET is_available=false WHERE id=(SELECT menu_item_id FROM combo_meal_component WHERE id=?)",
                firstComponent);
        em.clear();
        mvc.perform(get("/api/menu/combos")).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post("/api/orders/quote").with(csrf()).contentType("application/json")
                        .content("{\"items\":" + mixed + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Family Dinner Combo is currently unavailable. Review your cart."));
        jdbc.update("UPDATE menu_item SET is_available=true WHERE id=(SELECT menu_item_id FROM combo_meal_component WHERE id=?)",
                firstComponent);
        em.clear();
        jdbc.update("UPDATE combo_meal_component_option SET option_id=? WHERE component_id=?", alternate, firstComponent);
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(accepted))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_STALE"));
        jdbc.update("UPDATE combo_meal_component_option SET option_id=? WHERE component_id=?", option, firstComponent);
        jdbc.update("UPDATE combo_meal_component SET quantity=3 WHERE id=?", firstComponent);
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(accepted))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_STALE"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM restaurant_order WHERE id=?", Integer.class, request));
        jdbc.update("UPDATE combo_meal_component SET quantity=2 WHERE id=?", firstComponent);
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(accepted))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.comboLines[0].components[0].quantity").value(2))
                .andExpect(jsonPath("$.comboLines[0].components[0].options[0].name").value("Chicken"))
                .andExpect(jsonPath("$.comboLines[0].components[0].options[0].quantity").value(2));
        em.clear();
        jdbc.update("DELETE FROM combo_meal WHERE id=?", combo);
        jdbc.update("UPDATE restaurant_opening_hours SET is_active=false");
        mvc.perform(get("/api/orders/" + request).header("X-Order-Token", "b".repeat(64)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalMinor").value(9867))
                .andExpect(jsonPath("$.comboLines[0].name").value("Family Dinner Combo"));
        mvc.perform(get("/api/order-tracking").header("X-Order-View-Token", viewTokens.forEmail(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalMinor").value(9867))
                .andExpect(jsonPath("$.comboLines[0].name").value("Family Dinner Combo"));
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(accepted))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.totalMinor").value(9867))
                .andExpect(jsonPath("$.comboLines[0].name").value("Family Dinner Combo"));
    }

    private void verifyCatalogueAvailability(UUID combo) throws Exception {
        catalogueAvailability(true);
        jdbc.update("UPDATE restaurant_settings SET ordering_paused=true");
        em.clear();
        catalogueAvailability(false);
        jdbc.update("UPDATE restaurant_settings SET ordering_paused=false");
        em.clear();
        jdbc.update("""
                INSERT INTO restaurant_closed_date(id,closed_date,reason)
                VALUES (?, (CURRENT_TIMESTAMP AT TIME ZONE (SELECT timezone FROM restaurant_settings))::date, 'Holiday test closure')
                """, UUID.randomUUID());
        catalogueAvailability(false);
        jdbc.update("DELETE FROM restaurant_closed_date");
        catalogueAvailability(true);

        jdbc.update("UPDATE restaurant_opening_hours SET is_active=false");
        em.clear();
        catalogueAvailability(false);
        mvc.perform(get("/api/menu/collections")).andExpect(status().isOk())
                .andExpect(jsonPath("$").isNotEmpty());
        String lines = """
                [{"comboId":"%s","quantity":1}]
                """.formatted(combo).strip();
        mvc.perform(post("/api/orders/quote").with(csrf()).contentType("application/json")
                        .content("{\"items\":" + lines + "}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESTAURANT_CLOSED"));
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content("""
                {"requestId":"%s","trackingToken":"%s","customerName":"Test Guest","phone":"0400000000","notes":"","items":%s}
                """.formatted(UUID.randomUUID(), "a".repeat(64), lines)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESTAURANT_CLOSED"));

        jdbc.update("UPDATE combo_meal SET active=false WHERE id=?", combo);
        mvc.perform(get("/api/menu/combos")).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        jdbc.update("UPDATE combo_meal SET active=true WHERE id=?", combo);
        jdbc.update("UPDATE restaurant_opening_hours SET is_active=true");
        em.clear();
        catalogueAvailability(true);
    }

    private void catalogueAvailability(boolean orderable) throws Exception {
        mvc.perform(get("/api/menu/combos")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].available").value(orderable))
                .andExpect(jsonPath("$[0].line.name").value("Family Dinner Combo"))
                .andExpect(jsonPath("$[0].line.components.length()").value(4))
                .andExpect(jsonPath("$[0].line.unitPriceMinor").value(6990))
                .andExpect(jsonPath("$[0].line.savingsMinor").value(1170));
    }

    private void verifyExpandedLimits(UUID template) throws Exception {
        var lines = new java.util.ArrayList<java.util.Map<String, Object>>();
        for (int index = 0; index < 3; index++) {
            UUID copy = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO combo_meal(id,name,override_price_minor,active,display_order,created_at,updated_at)
                    VALUES (?,'Large combo',6990,true,0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                    """, copy);
            jdbc.update("""
                    INSERT INTO combo_meal_component
                    SELECT gen_random_uuid(), ?, menu_item_id, variation_id, collection_id, 20, display_order
                    FROM combo_meal_component WHERE combo_id=?
                    """, copy, template);
            lines.add(java.util.Map.of("comboId", copy, "quantity", 20));
        }
        mvc.perform(post("/api/orders/quote").with(csrf()).contentType("application/json")
                        .content(json.writeValueAsString(java.util.Map.of("items", lines))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Reduce Combo Meal quantities to continue"));
        for (var line : lines) jdbc.update("DELETE FROM combo_meal WHERE id=?", line.get("comboId"));
    }

    private String quote(String lines, int total, int surcharge) throws Exception {
        var result = mvc.perform(post("/api/orders/quote").with(csrf()).contentType("application/json")
                        .content("{\"items\":" + lines + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalMinor").value(total))
                .andExpect(jsonPath("$.financialSnapshot.holidaySurchargeMinor").value(surcharge))
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString()).path("quotationToken").asText();
    }
}
