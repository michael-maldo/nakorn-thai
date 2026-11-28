package au.com.nakornthai.ordering.createorder;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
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

@SpringBootTest(properties={"ONLINE_ORDERING_ENABLED=true", "nakorn.holiday-surcharge.enabled=true",
        "nakorn.quotation.signing-key-base64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@AutoConfigureMockMvc @Transactional
@EnabledIfEnvironmentVariable(named="DB_TEST_URL", matches=".+")
class QuotationIntegrationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> System.getenv("DB_TEST_URL"));
        p.add("spring.datasource.username", () -> System.getenv("DB_TEST_USERNAME"));
        p.add("spring.datasource.password", () -> System.getenv("DB_TEST_PASSWORD"));
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired jakarta.persistence.EntityManager em;

    @Test void confirmedHolidayOrderPersistsAndReplaySurvivesHolidayChange() throws Exception {
        jdbc.update("DELETE FROM restaurant_closed_date");
        jdbc.update("DELETE FROM restaurant_opening_hours");
        for (int day=1; day<=7; day++) {
            jdbc.update("INSERT INTO restaurant_opening_hours(id,day_of_week,opens_at,closes_at) VALUES (?,?,'00:00','12:00')", UUID.randomUUID(), day);
            jdbc.update("INSERT INTO restaurant_opening_hours(id,day_of_week,opens_at,closes_at) VALUES (?,?,'12:00','00:00')", UUID.randomUUID(), day);
        }
        var holiday=UUID.randomUUID();
        jdbc.update("INSERT INTO restaurant_holiday_definition(id,name,start_date,end_date,recurrence,surcharge_percentage) VALUES (?,'Quote test',CURRENT_DATE-1,CURRENT_DATE+1,'ONE_TIME',15.00)", holiday);
        var category=UUID.randomUUID(); var item=UUID.randomUUID(); var variation=UUID.randomUUID(); var collection=UUID.randomUUID();
        jdbc.update("INSERT INTO menu_category(id,name,slug) VALUES (?,'Quote test',?)",category,"quote-"+category);
        jdbc.update("INSERT INTO menu_item(id,category_id,name,slug,description,status) VALUES (?,?,'Test curry',?,'Fresh','PUBLISHED')",item,category,"quote-"+item);
        jdbc.update("INSERT INTO menu_item_variation(id,menu_item_id,name,price_minor,is_default) VALUES (?,?,'Standard',8550,true)",variation,item);
        jdbc.update("INSERT INTO menu_collection(id,name,slug,status) VALUES (?,'Quote test',?,'PUBLISHED')",collection,"quote-"+collection);
        jdbc.update("INSERT INTO menu_collection_item(collection_id,menu_item_id) VALUES (?,?)",collection,item);
        var order=UUID.randomUUID(); var verification=UUID.randomUUID();
        jdbc.update("INSERT INTO contact_verification(id,channel,destination_hash,created_at,expires_at,verified_at) VALUES (?,'SMS',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP+INTERVAL '10 minutes',CURRENT_TIMESTAMP)",verification,au.com.nakornthai.notification.domain.ContactDestination.hash("SMS:+61400000000"));
        String lines = "[{\"variationId\":\"%s\",\"collectionId\":\"%s\",\"quantity\":1,\"expectedUnitPriceMinor\":8550,\"selectedOptions\":[]}]".formatted(variation,collection);
        String base = "{\"requestId\":\"%s\",\"trackingToken\":\"%s\",\"customerName\":\"Test\",\"phone\":\"0400000000\",\"notes\":\"\",\"phoneVerificationId\":\"%s\",\"items\":%s".formatted(order,"a".repeat(64),verification,lines);
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(base+"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_REQUIRED"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM restaurant_order WHERE id=?", Integer.class, order));
        String response=mvc.perform(post("/api/orders/quote").with(csrf()).contentType("application/json").content("{\"items\":"+lines+"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.financialSnapshot.baseTotalMinor").value(8550))
                .andExpect(jsonPath("$.financialSnapshot.holidaySurchargeMinor").value(1283))
                .andExpect(jsonPath("$.totalMinor").value(9833)).andReturn().getResponse().getContentAsString();
        String quote=json.readTree(response).path("quotationToken").asText();
        String confirmed=base+",\"quotationToken\":\""+quote+"\"}";
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM restaurant_order WHERE id=?", Integer.class, order));
        assertNull(jdbc.queryForObject("SELECT consumed_order_id FROM contact_verification WHERE id=?", UUID.class, verification));
        String tampered = quote.substring(0, quote.length()-1) + (quote.endsWith("0") ? "1" : "0");
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json")
                .content(base+",\"quotationToken\":\""+tampered+"\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_INVALID"));
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json")
                .content(confirmed.replace("\"quantity\":1", "\"quantity\":2")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_STALE"));
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json")
                .content(confirmed.replace(variation.toString(), UUID.randomUUID().toString())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_STALE"));
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json")
                .content(confirmed.replace(collection.toString(), UUID.randomUUID().toString())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_STALE"));
        assertNull(jdbc.queryForObject("SELECT consumed_order_id FROM contact_verification WHERE id=?", UUID.class, verification));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM restaurant_order_event WHERE order_id=?", Integer.class, order));
        var oldSigner = new QuotationTokens(new byte[32],
                java.time.Clock.offset(java.time.Clock.systemUTC(), java.time.Duration.ofMinutes(-10)),
                java.time.Duration.ofMinutes(5));
        var digest = java.util.HexFormat.of().parseHex(quote.split("\\.")[3]);
        String expired = oldSigner.issue(digest).token();
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json")
                .content(base+",\"quotationToken\":\""+expired+"\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_EXPIRED"));
        jdbc.update("UPDATE menu_item_variation SET price_minor=9000 WHERE id=?", variation);
        em.clear();
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(confirmed))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_STALE"));
        jdbc.update("UPDATE menu_item_variation SET price_minor=8550 WHERE id=?", variation);
        jdbc.update("UPDATE restaurant_holiday_definition SET active=false WHERE id=?", holiday);
        em.clear();
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(confirmed))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_STALE"));
        jdbc.update("UPDATE restaurant_holiday_definition SET active=true WHERE id=?", holiday);
        em.clear();
        assertNull(jdbc.queryForObject("SELECT consumed_order_id FROM contact_verification WHERE id=?", UUID.class, verification));
        jdbc.update("UPDATE restaurant_holiday_definition SET surcharge_percentage=20 WHERE id=?",holiday);
        em.clear();
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(confirmed))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTATION_STALE"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM restaurant_order WHERE id=?", Integer.class, order));
        jdbc.update("UPDATE restaurant_holiday_definition SET surcharge_percentage=15 WHERE id=?",holiday);
        em.clear();
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(confirmed))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.totalMinor").value(9833));
        assertEquals(1283L,jdbc.queryForObject("SELECT holiday_surcharge_minor FROM restaurant_order WHERE id=?",Long.class,order));
        mvc.perform(get("/api/staff/orders/"+order).with(user("front").roles("FOH")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalMinor").value(9833))
                .andExpect(jsonPath("$.financialSnapshot.baseTotalMinor").value(8550))
                .andExpect(jsonPath("$.financialSnapshot.holidaySurchargeMinor").value(1283));
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json")
                .content(base+",\"quotationToken\":\""+expired+"\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.totalMinor").value(9833));
        jdbc.update("UPDATE restaurant_holiday_definition SET surcharge_percentage=20 WHERE id=?",holiday);
        mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(confirmed))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.totalMinor").value(9833));
    }
}
