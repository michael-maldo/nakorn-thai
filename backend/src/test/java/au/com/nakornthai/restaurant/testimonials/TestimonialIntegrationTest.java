package au.com.nakornthai.restaurant.testimonials;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "DB_TEST_URL", matches = ".+")
class TestimonialIntegrationTest {
    private static final String STAFF = "/api/staff/restaurant/testimonials";
    private static final String PUBLIC = "/api/public/testimonials";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired TestimonialService service;
    @MockitoSpyBean Clock clock;

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("DB_TEST_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("DB_TEST_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("DB_TEST_PASSWORD"));
    }

    @BeforeEach void reset() {
        jdbc.update("delete from testimonial_audit");
        jdbc.update("delete from customer_testimonial");
        jdbc.update("update testimonial_settings set enabled=false,maximum=3,ordering='NEWEST_SELECTED',version=0");
    }

    @Test void gatesStaffAndDefaultsToDisabled() throws Exception {
        assertEquals(Boolean.TRUE, jdbc.queryForObject("select success from flyway_schema_history where version='46'", Boolean.class));
        mvc.perform(get(PUBLIC)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.testimonials").isEmpty());
        mvc.perform(get(STAFF)).andExpect(status().isUnauthorized());
        mvc.perform(get(STAFF).with(user("foh").roles("FOH"))).andExpect(status().isForbidden());
        mvc.perform(post(STAFF).with(user("admin").roles("ADMIN")).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/public/google-reviews")).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.reviews").isEmpty());
    }

    @Test void rejectsMissingPermissionProviderSourceAndPrivateContacts() throws Exception {
        setTime("2026-12-01T00:00:00Z");
        for (String input : List.of(body().replace("\"publicationPermission\":true", "\"publicationPermission\":false"),
                body().replace("DIRECT_CUSTOMER", "GOOGLE"),
                body().replace("\"directCustomer\":true", "\"directCustomer\":false"),
                body().replace("2027-06-01", "2026-05-01"), body().replace("CASE-42", "someone@example.test"),
                body().replace("Synthetic feedback.", "Call 0412 345 678"))) {
            mvc.perform(post(STAFF).with(user("admin").roles("ADMIN")).with(csrf())
                    .contentType("application/json").content(input)).andExpect(status().isBadRequest());
        }
        assertTrue(service.workspace().entries().isEmpty());
    }

    @Test void consentSelectionWithdrawalAndDeletionAreAuditedAndPrivate() throws Exception {
        setTime("2026-12-01T00:00:00Z");
        mvc.perform(post(STAFF).with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content(body()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.entries[0].permissionStatus").value("ELIGIBLE"));
        UUID id = service.workspace().entries().getFirst().id();
        service.select(id, true, "admin");
        assertEquals(1, service.workspace().preview().size());
        assertTrue(service.feed().testimonials().isEmpty());
        mvc.perform(put(STAFF + "/settings").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content("""
                    {"enabled":true,"maximum":3,"ordering":"NEWEST_SELECTED","version":0}
                    """)).andExpect(status().isOk());
        mvc.perform(get(PUBLIC)).andExpect(status().isOk()).andExpect(jsonPath("$.testimonials[0].wording").value("Synthetic feedback."))
                .andExpect(jsonPath("$.testimonials[0].source").value("DIRECT_CUSTOMER"))
                .andExpect(jsonPath("$.testimonials[0].permissionReference").doesNotExist())
                .andExpect(jsonPath("$.testimonials[0].permissionUntil").doesNotExist());
        service.select(id, false, "admin");
        assertTrue(service.feed().testimonials().isEmpty());
        service.select(id, true, "admin");
        service.withdraw(id, "admin");
        assertTrue(service.feed().testimonials().isEmpty());
        mvc.perform(post(STAFF + "/" + id + "/selection").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content("{\"selected\":true}")).andExpect(status().isConflict());
        service.delete(id, "admin");
        assertTrue(service.workspace().entries().isEmpty());
        assertEquals(List.of("CREATED","SELECTED","SETTINGS","DESELECTED","SELECTED","WITHDRAWN","DELETED"),
                jdbc.queryForList("select action from testimonial_audit order by id", String.class));
    }

    @Test void ordersLimitsRotatesAndExpires() {
        setTime("2026-12-01T00:00:00Z");
        for (int i = 0; i < 10; i++) {
            String reference = "CASE-" + i;
            var id = service.create(new TestimonialService.Create("DIRECT_CUSTOMER", "Synthetic wording " + i, "Fixture " + i,
                    "CASE-" + i, java.time.LocalDate.parse("2026-11-30"), java.time.LocalDate.parse("2026-12-02"),
                    true, true), "admin").entries().stream().filter(e -> e.permissionReference().equals(reference))
                    .findFirst().orElseThrow().id();
            setTime("2026-12-01T00:00:" + (10 + i) + "Z");
            service.select(id, true, "admin");
        }
        long version = 0;
        for (int count : List.of(3, 6, 9)) {
            service.save(new TestimonialService.Settings(true, count, "NEWEST_SELECTED", version++), "admin");
            assertEquals(count, service.feed().testimonials().size());
            assertEquals("Fixture 9", service.feed().testimonials().getFirst().displayName());
        }
        service.save(new TestimonialService.Settings(true, 3, "ROTATE", version), "admin");
        var today = service.feed().testimonials();
        setTime("2026-12-02T00:00:00Z");
        assertNotEquals(today, service.feed().testimonials());
        assertEquals(service.feed().testimonials(), service.workspace().preview());
        setTime("2026-12-02T14:00:00Z");
        assertTrue(service.feed().testimonials().isEmpty());
        setTime("2027-01-05T00:00:00Z");
        service.purge();
        assertTrue(service.workspace().entries().isEmpty());
    }

    private void setTime(String instant) { doReturn(Instant.parse(instant)).when(clock).instant(); }

    private static String body() {
        return """
                {"source":"DIRECT_CUSTOMER","wording":"Synthetic feedback.","displayName":"Fixture Guest","permissionReference":"CASE-42",
                 "permissionGrantedOn":"2026-11-30","permissionUntil":"2027-06-01",
                 "directCustomer":true,"publicationPermission":true}
                """;
    }
}
