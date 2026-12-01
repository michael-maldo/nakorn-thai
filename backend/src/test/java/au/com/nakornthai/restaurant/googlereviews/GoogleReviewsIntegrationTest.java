package au.com.nakornthai.restaurant.googlereviews;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.support.TransactionTemplate;
import au.com.nakornthai.restaurant.configuration.CredentialCipher;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"GOOGLE_REVIEWS_PUBLIC_USE_APPROVED=true", "google.reviews.sync-delay-ms=3600000"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "DB_TEST_URL", matches = ".+")
class GoogleReviewsIntegrationTest {
    private static final String LOCATION = "accounts/11/locations/22";
    private static final String ADMIN_ROOT = "/api/staff/restaurant/google-reviews";
    private static final String PUBLIC = "/api/public/google-reviews";
    private static final Instant JAN = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant FEB = Instant.parse("2026-02-01T00:00:00Z");

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("DB_TEST_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("DB_TEST_USERNAME", "nakorn_test"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("DB_TEST_PASSWORD", ""));
        registry.add("NAKORN_CREDENTIAL_MASTER_KEY", () -> Base64.getEncoder().encodeToString(new byte[32]));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired GoogleReviewsService service;
    @Autowired CredentialCipher cipher;
    @Autowired TransactionTemplate transactions;
    @Autowired @Qualifier("googleReviewsScheduler") TaskScheduler scheduler;
    @Autowired au.com.nakornthai.shared.security.JwtService jwt;
    @Autowired au.com.nakornthai.identity.infrastructure.SpringDataStaffSessionRepository sessions;
    @MockitoBean GoogleBusinessClient google;
    @MockitoSpyBean Clock clock;
    UUID owner, other;

    @BeforeEach void fixtures() {
        jdbc.update("delete from google_review_oauth");
        jdbc.update("delete from google_review_selection");
        jdbc.update("""
                update google_review_connection set refresh_credential=null, location_resource=null, location_title=null, location_address=null, maps_url=null, metadata_loaded_at=null,
                  authorization_expired=false, generation=?, last_attempt=null,last_success=null,sync_error=null,total_reviews=null,overall_rating=null,
                  homepage_enabled=false,homepage_limit=6,homepage_order='NEWEST_SELECTED' where restaurant_id=1
                """, UUID.randomUUID());
        owner = staffSession();
        other = staffSession();
        when(google.configuration()).thenReturn(GoogleBusinessClient.OAuthConfiguration.READY);
        when(google.authorize(anyString(), anyString())).thenAnswer(call ->
                URI.create("https://accounts.google.com/o/oauth2/v2/auth?state=" + call.getArgument(0)));
        when(google.exchange(eq("test-code"), matches("[A-Za-z0-9_-]{43}")))
                .thenReturn(new GoogleBusinessClient.Token("access", "private-refresh"));
        when(google.refresh("private-refresh")).thenReturn(new GoogleBusinessClient.Token("access", null));
        when(google.locations("access")).thenReturn(new GoogleBusinessClient.LocationListing(
                List.of(new GoogleBusinessClient.Location(LOCATION, "Test restaurant", "Melbourne", null)), Instant.MAX));
        when(google.reviews("access", LOCATION)).thenReturn(new GoogleBusinessClient.Snapshot(List.of(
                new GoogleBusinessClient.Review("one", "Anna", 5, "Original review", JAN, JAN, "Private reply"),
                new GoogleBusinessClient.Review("two", "Bill", 2, "Second review", FEB, FEB, "")), 2, 3.5));
        when(google.revoke("private-refresh")).thenReturn(true);
    }

    @AfterEach void removeTestStaff() {
        List<UUID> users = jdbc.queryForList("select user_id from staff_session where id in (?,?)", UUID.class, owner, other);
        jdbc.update("delete from staff_session where id in (?,?)", owner, other);
        users.forEach(id -> jdbc.update("delete from staff_user where id=?", id));
    }

    @Test void validatesStateAndBindsCallbackToTheInitiatingSession() throws Exception {
        String bearer = "Bearer " + jwt.issue(sessions.findById(owner).orElseThrow().getUser(), owner);
        String authorize = mvc.perform(post("/api/staff/restaurant/integrations/google/connect")
                        .header("Authorization", bearer).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String state = URI.create(com.jayway.jsonpath.JsonPath.read(authorize, "$.authorizationUrl"))
                .getQuery().substring("state=".length());
        assertFalse(service.callback("bad-state", "test-code"));
        mvc.perform(get("/api/integrations/google/callback").param("state", state).param("code", "test-code"))
                .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Return to StaffPlatform")));
        assertFalse(service.callback(state, "test-code"));
        assertEquals("DISCONNECTED", service.finish(other).state());
        assertEquals("AUTHORIZATION_RECEIVED", service.status(owner).state());
        mvc.perform(post("/api/staff/restaurant/integrations/google/complete")
                        .header("Authorization", bearer).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("LOCATION_REQUIRED"));
        String cipher = jdbc.queryForObject("select refresh_credential from google_review_connection where restaurant_id=1", String.class);
        assertTrue(cipher.startsWith("v1:"));
        assertFalse(cipher.contains("private-refresh"));
        String revoked = start(other);
        jdbc.update("update staff_session set revoked_at=now() where id=?", other);
        assertFalse(service.callback(revoked, "test-code"));
        String expired = start(owner);
        jdbc.update("update google_review_oauth set expires_at=now() where staff_session_id=?", owner);
        assertFalse(service.callback(expired, "test-code"));
        verify(google, times(1)).exchange(anyString(), anyString());
    }

    @Test void adminStatusReportsReadinessWithoutCredentialValues() throws Exception {
        String route = "/api/staff/restaurant/integrations/google/status";
        String bearer = "Bearer " + jwt.issue(sessions.findById(owner).orElseThrow().getUser(), owner);
        mvc.perform(get(route).header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.configurationStatus").value("READY"));
        when(google.configuration()).thenReturn(GoogleBusinessClient.OAuthConfiguration.MISSING_OAUTH_SETTINGS);
        mvc.perform(get(route).header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.configurationStatus").value("MISSING_OAUTH_SETTINGS"))
                .andExpect(jsonPath("$.clientId").doesNotExist())
                .andExpect(jsonPath("$.clientSecret").doesNotExist())
                .andExpect(jsonPath("$.redirectUri").doesNotExist());
    }

    @Test void restrictsStaffAccessAndRequiresCsrfWhileFeedIsPublic() throws Exception {
        mvc.perform(get(ADMIN_ROOT)).andExpect(status().isUnauthorized());
        mvc.perform(get(ADMIN_ROOT).with(user("foh").roles("FOH"))).andExpect(status().isForbidden());
        mvc.perform(post(ADMIN_ROOT + "/sync").with(user("owner").roles("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get(PUBLIC)).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.curated").value(true)).andExpect(jsonPath("$.reviews").isEmpty())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/integrations/google/callback").param("state", "invalid"))
                .andExpect(status().isBadRequest()).andExpect(header().string("Referrer-Policy", "no-referrer"));
    }

    @Test void rejectsPublicationEvenWithApprovalFlagAndPreservesStaffReviewLifecycle() throws Exception {
        assertTrue(service.callback(start(owner), "test-code"));
        service.finish(owner);
        assertThrows(ResponseStatusException.class, () -> service.location("accounts/11/locations/99"));
        service.location(LOCATION);
        awaitSync();
        assertEquals(2, service.status(owner).totalReviews());
        assertEquals(3.5, service.status(owner).rating());
        assertEquals("Bill", service.reviews("", "all", 0, "newest", 0).reviews().getFirst().reviewer());
        assertEquals("Anna", service.reviews("", "all", 0, "highest", 0).reviews().getFirst().reviewer());
        var anna = service.reviews("original", "unfeatured", 5, "oldest", 0).reviews().getFirst();
        mvc.perform(patch(ADMIN_ROOT + "/" + anna.id() + "/publication").with(user("admin").roles("ADMIN"))
                        .with(csrf()).contentType("application/json").content("{\"featured\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(ADMIN_ROOT + "/display-settings").with(user("admin").roles("ADMIN"))
                        .with(csrf()).contentType("application/json")
                        .content("{\"enabled\":true,\"maximum\":3,\"ordering\":\"ROTATE\"}"))
                .andExpect(status().isForbidden());
        jdbc.update("update google_review_connection set homepage_enabled=true where restaurant_id=1");
        assertFalse(service.settings().enabled());
        mvc.perform(get(PUBLIC)).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.reviews").isEmpty());
        mvc.perform(get(ADMIN_ROOT + "/preview").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reviews").isEmpty());

        when(google.reviews("access", LOCATION)).thenReturn(new GoogleBusinessClient.Snapshot(List.of(
                new GoogleBusinessClient.Review("one", "Anna", 4, "Edited review", JAN, FEB, "")), 1, 4.0));
        service.sync();
        var edited = service.reviews("", "all", 0, "newest", 0);
        assertEquals("Edited review", edited.reviews().getFirst().comment());
        assertEquals(1, edited.total());
        var lastSuccess = service.status(owner).lastSuccess();

        when(google.reviews("access", LOCATION)).thenThrow(new GoogleBusinessClient.Failure("Google unavailable", false));
        service.sync();
        assertEquals("ERROR", service.status(owner).state());
        assertEquals(lastSuccess, service.status(owner).lastSuccess());
        assertEquals(1, service.reviews("", "all", 0, "newest", 0).total());
        when(google.refresh("private-refresh")).thenThrow(new GoogleBusinessClient.Failure("Expired", true));
        service.sync();
        assertEquals("EXPIRED", service.status(owner).state());
        assertNull(service.status(owner).rating());
        assertEquals(0, service.reviews("", "all", 0, "newest", 0).total());
        assertTrue(service.disconnect());
        verify(google).revoke("private-refresh");
    }

    @Test void pagesResultsAndPurgesLegacyContentIndependentlyOfGoogle() throws Exception {
        assertTrue(service.callback(start(owner), "test-code"));
        service.finish(owner);
        var reviews = java.util.stream.IntStream.range(0, 26).mapToObj(i ->
                new GoogleBusinessClient.Review("id" + i, "Reviewer " + i, 5, "Comment " + i,
                        JAN.plusSeconds(i), JAN.plusSeconds(i), "")).toList();
        when(google.reviews("access", LOCATION)).thenReturn(new GoogleBusinessClient.Snapshot(reviews, 482, 4.599999904632568));
        service.location(LOCATION);
        awaitSync();
        var first = service.reviews("", "all", 0, "oldest", 0);
        var second = service.reviews("", "all", 0, "oldest", 1);
        assertEquals(482, service.status(owner).totalReviews());
        assertEquals(4.599999904632568, service.status(owner).rating());
        assertEquals(26, first.total());
        assertEquals(25, first.reviews().size());
        assertTrue(first.hasMore());
        assertEquals("Reviewer 25", second.reviews().getFirst().reviewer());
        assertFalse(second.hasMore());
        assertNull(jdbc.queryForObject("select overall_rating from google_review_connection where restaurant_id=1", Double.class));
        jdbc.update("""
                update google_review_connection set location_title='Legacy test label',metadata_loaded_at=now()-interval '2 days',
                    total_reviews=482,overall_rating=4.6,last_success=now()-interval '3 hours' where restaurant_id=1
                """);
        jdbc.update("""
                insert into google_review_selection(restaurant_id,location_id,review_key,featured,updated_by)
                values (1,'legacy-location','legacy-review',true,'synthetic-admin')
                """);
        assertEquals("Test restaurant", service.status(owner).businessName());
        assertEquals(0, service.status(owner).featuredCount());
        service.cleanup();
        assertNull(jdbc.queryForObject("select location_title from google_review_connection where restaurant_id=1", String.class));
        assertNull(jdbc.queryForObject("select total_reviews from google_review_connection where restaurant_id=1", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from google_review_selection", Integer.class));
    }

    @Test void expiryHidesCachedContentBeforeCleanupRuns() throws Exception {
        assertTrue(service.callback(start(owner), "test-code"));
        service.finish(owner);
        service.location(LOCATION);
        awaitSync();
        assertEquals(2, service.reviews("", "all", 0, "newest", 0).total());
        var lastSuccess = service.status(owner).lastSuccess();
        doReturn(Instant.now().plus(Duration.ofHours(2))).when(clock).instant();
        assertEquals(0, service.reviews("", "all", 0, "newest", 0).total());
        assertNull(service.status(owner).rating());
        assertEquals(lastSuccess, service.status(owner).lastSuccess());
        service.cleanup();
        assertEquals(0, service.reviews("", "all", 0, "newest", 0).total());
        verify(google, times(1)).reviews("access", LOCATION);
    }

    @Test void manualAndScheduledSyncCoalesceAndTryOneFreshTokenAfterUnauthorized() throws Exception {
        assertTrue(service.callback(start(owner), "test-code"));
        service.finish(owner);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(google.reviews("access", LOCATION)).thenAnswer(call -> {
            entered.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            throw new GoogleBusinessClient.Failure("Unauthorized", false, true);
        }).thenReturn(new GoogleBusinessClient.Snapshot(List.of(), 0, null));
        service.location(LOCATION);
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            service.requestSync();
            service.scheduledSync();
        } finally {
            release.countDown();
        }
        awaitSync();
        verify(google, times(2)).reviews("access", LOCATION);
        assertNotNull(service.status(owner).lastSuccess());
    }

    @Test void providerCacheRestrictionWithdrawsSnapshotWithoutAdvancingSuccess() throws Exception {
        assertTrue(service.callback(start(owner), "test-code"));
        service.finish(owner);
        service.location(LOCATION);
        awaitSync();
        var successful = service.status(owner).lastSuccess();
        when(google.reviews("access", LOCATION))
                .thenReturn(new GoogleBusinessClient.Snapshot(List.of(), 0, null, Instant.EPOCH));
        service.sync();
        assertEquals(successful, service.status(owner).lastSuccess());
        assertFalse(service.status(owner).snapshotAvailable());
        assertEquals(0, service.reviews("", "all", 0, "newest", 0).total());
        assertEquals("ERROR", service.status(owner).state());
    }

    @Test void disabledIntegrationDoesNotExposeStoredConnectionOrCallGoogle() throws Exception {
        assertTrue(service.callback(start(owner), "test-code"));
        service.finish(owner);
        service.location(LOCATION);
        awaitSync();
        clearInvocations(google);
        var disabled = new GoogleReviewsService(jdbc, transactions, google, cipher, clock, false, 3_600_000, scheduler);
        assertEquals("DISABLED", disabled.status(owner).configurationStatus());
        assertNull(disabled.status(owner).location());
        assertEquals(0, disabled.reviews("", "all", 0, "newest", 0).total());
        assertFalse(disabled.feed().enabled());
        assertThrows(ResponseStatusException.class, disabled::requestSync);
        disabled.scheduledSync();
        verifyNoInteractions(google);
        assertNotNull(jdbc.queryForObject("select refresh_credential from google_review_connection where restaurant_id=1", String.class));
    }

    @Test void storesRotatedRefreshTokenEvenWhenReviewsFailAndUsesAccessUntilExpiry() throws Exception {
        assertTrue(service.callback(start(owner), "test-code"));
        service.finish(owner);
        service.location(LOCATION);
        awaitSync();
        when(google.refresh("private-refresh")).thenReturn(new GoogleBusinessClient.Token("new-access", "rotated", 3600));
        when(google.reviews("new-access", LOCATION)).thenThrow(new GoogleBusinessClient.Failure("Partial failure", false));
        clearInvocations(google);
        var success = service.status(owner).lastSuccess();
        service.sync();
        service.sync();
        assertEquals(success, service.status(owner).lastSuccess());
        verify(google, times(1)).refresh("private-refresh");
        verify(google, times(2)).reviews("new-access", LOCATION);
        String stored = jdbc.queryForObject("select refresh_credential from google_review_connection where restaurant_id=1", String.class);
        assertEquals("rotated", cipher.decrypt("google-reviews:restaurant:1", stored));
        doReturn(Instant.now().plus(Duration.ofHours(1))).when(clock).instant();
        when(google.refresh("rotated")).thenReturn(new GoogleBusinessClient.Token("access", null));
        service.sync();
        verify(google).refresh("rotated");
        assertEquals("CONNECTED", service.status(owner).state());
    }

    @Test void failedNewLocationNeverServesCachedReviewsFromPreviousLocation() throws Exception {
        assertTrue(service.callback(start(owner), "test-code"));
        service.finish(owner);
        service.location(LOCATION);
        awaitSync();
        String second = "accounts/11/locations/33";
        when(google.locations("access")).thenReturn(new GoogleBusinessClient.LocationListing(
                List.of(new GoogleBusinessClient.Location(second, "Second test location", "", null)), Instant.MAX));
        when(google.reviews("access", second)).thenThrow(new GoogleBusinessClient.Failure("Unavailable", false));
        service.location(second);
        for (int i = 0; i < 150 && "SYNCING".equals(service.status(owner).state()); i++) Thread.sleep(20);
        assertEquals("ERROR", service.status(owner).state());
        assertEquals(second, service.status(owner).location());
        assertNull(service.status(owner).lastSuccess());
        assertEquals(0, service.reviews("", "all", 0, "newest", 0).total());
    }

    @Test void databaseWriteFailurePreservesLastCommittedSnapshotAndRecordsFailure() throws Exception {
        assertTrue(service.callback(start(owner), "test-code"));
        service.finish(owner);
        service.location(LOCATION);
        awaitSync();
        var successful = service.status(owner).lastSuccess();
        when(google.reviews("access", LOCATION)).thenReturn(new GoogleBusinessClient.Snapshot(List.of(), 0, null));
        jdbc.execute("""
                create function reject_synthetic_review_snapshot() returns trigger language plpgsql as $$
                begin
                    if new.last_success is distinct from old.last_success then
                        raise exception 'Synthetic snapshot write failure';
                    end if;
                    return new;
                end
                $$
                """);
        try {
            jdbc.execute("""
                    create trigger reject_synthetic_review_snapshot before update on google_review_connection
                    for each row execute function reject_synthetic_review_snapshot()
                    """);
            service.sync();
            assertEquals("ERROR", service.status(owner).state());
            assertEquals(successful, service.status(owner).lastSuccess());
            assertEquals(2, service.reviews("", "all", 0, "newest", 0).total());
        } finally {
            jdbc.execute("drop trigger if exists reject_synthetic_review_snapshot on google_review_connection");
            jdbc.execute("drop function reject_synthetic_review_snapshot()");
        }
    }

    private void awaitSync() throws Exception {
        for (int i = 0; i < 150 && "SYNCING".equals(service.status(owner).state()); i++) Thread.sleep(20);
        assertEquals("CONNECTED", service.status(owner).state());
    }

    private String start(UUID session) { return URI.create(service.connect(session)).getQuery().substring("state=".length()); }

    private UUID staffSession() {
        UUID user = UUID.randomUUID(), session = UUID.randomUUID();
        jdbc.update("""
                insert into staff_user(id,username,password_hash,role,created_at,updated_at)
                values (?,?,?,'ADMIN',now(),now())
                """, user, "google-" + user, "unused-test-hash");
        jdbc.update("""
                insert into staff_session(id,user_id,refresh_hash,created_at,expires_at)
                values (?,?,?,now(),now()+interval '1 hour')
                """, session, user, "unused-test-hash");
        return session;
    }
}
