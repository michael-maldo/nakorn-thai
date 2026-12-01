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

@SpringBootTest(properties = "GOOGLE_REVIEWS_PUBLIC_USE_APPROVED=true")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "DB_TEST_URL", matches = ".+")
class GoogleReviewsIntegrationTest {
    private static final String LOCATION = "accounts/11/locations/22";
    private static final String ADMIN_ROOT = "/api/staff/restaurant/google-reviews";
    private static final String PUBLIC = "/api/public/google-reviews";
    private static final Instant JAN = Instant.parse("2026-01-01T00:00:00Z");
    private static final GoogleBusinessClient.ReviewOrder RECENT = GoogleBusinessClient.ReviewOrder.RECENT;
    private static final GoogleBusinessClient.ReviewOrder HIGHEST = GoogleBusinessClient.ReviewOrder.HIGHEST;
    private static final java.util.concurrent.atomic.AtomicLong FIXTURES = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicReference<Instant> time = new java.util.concurrent.atomic.AtomicReference<>();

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
    @Autowired au.com.nakornthai.shared.security.JwtService jwt;
    @Autowired au.com.nakornthai.identity.infrastructure.SpringDataStaffSessionRepository sessions;
    @MockitoBean GoogleBusinessClient google;
    @MockitoSpyBean Clock clock;
    UUID owner, other;

    @BeforeEach void fixtures() {
        time.set(Instant.now().plus(Duration.ofDays(FIXTURES.incrementAndGet())));
        doAnswer(call -> time.get()).when(clock).instant();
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
        when(google.reviews("access", LOCATION, RECENT, "")).thenReturn(page("First", "next", Instant.MAX, false));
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

    @Test void onlyCleanupIsScheduled() {
        var scheduled = java.util.Arrays.stream(GoogleReviewsService.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(org.springframework.scheduling.annotation.Scheduled.class))
                .map(java.lang.reflect.Method::getName).toList();
        assertEquals(List.of("cleanup"), scheduled);
    }

    @Test void disconnectWhileProviderRespondsDiscardsInFlightPage() throws Exception {
        connected();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(google.reviews("access", LOCATION, RECENT, "")).thenAnswer(call -> {
            entered.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return page("Old location", "", Instant.MAX, false);
        });
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var fetching = executor.submit(() -> reject(() -> service.reviews(RECENT, "")));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertTrue(service.disconnect());
            release.countDown();
            assertEquals(409, fetching.get(5, TimeUnit.SECONDS));
            assertEquals("DISCONNECTED", service.status(owner).state());
            assertNull(service.status(owner).lastSuccess());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test void authorizedPostGetsOnePageAndRetiredRoutesDoNotCallGoogle() throws Exception {
        connected();
        verify(google, never()).reviews(anyString(), anyString(), any(), anyString());
        service.status(owner);
        service.cleanup();
        for (var method : List.of(get(ADMIN_ROOT), post(ADMIN_ROOT + "/sync").with(csrf())))
            mvc.perform(method.with(user("admin").roles("ADMIN"))).andExpect(status().isGone());
        mvc.perform(post(ADMIN_ROOT + "/page").with(csrf()).contentType("application/json").content("{\"order\":\"RECENT\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(ADMIN_ROOT + "/page").with(csrf()).with(user("foh").roles("FOH"))
                        .contentType("application/json").content("{\"order\":\"RECENT\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(ADMIN_ROOT + "/page").header("Authorization", bearer()).contentType("application/json")
                        .content("{\"order\":\"RECENT\"}")).andExpect(status().isForbidden());
        verify(google, never()).reviews(anyString(), anyString(), any(), anyString());
        var response = mvc.perform(post(ADMIN_ROOT + "/page").with(csrf()).header("Authorization", bearer())
                        .contentType("application/json").content("{\"order\":\"RECENT\"}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalReviews").value(482)).andExpect(jsonPath("$.reviews.length()").value(1))
                .andExpect(jsonPath("$.nextCursor").isString()).andReturn().getResponse();
        String cursor = com.jayway.jsonpath.JsonPath.read(response.getContentAsString(), "$.nextCursor");
        assertFalse(cursor.contains("next"));
        verify(google).reviews("access", LOCATION, RECENT, "");
        assertNull(jdbc.queryForObject("select overall_rating from google_review_connection where restaurant_id=1", Double.class));
        advance(2);
        when(google.reviews("access", LOCATION, RECENT, "next")).thenReturn(page("Second", "", Instant.MAX, false));
        assertEquals("Second", service.reviews(RECENT, cursor).reviews().getFirst().comment());
        verify(google).reviews("access", LOCATION, RECENT, "next");
    }

    @Test void legacyCleanupAndPublicationRemainClosed() throws Exception {
        connected();
        jdbc.update("""
                update google_review_connection set location_title='Legacy', total_reviews=482, overall_rating=4.6,
                    homepage_enabled=true where restaurant_id=1
                """);
        jdbc.update("""
                insert into google_review_selection(restaurant_id,location_id,review_key,featured,updated_by)
                values (1,'legacy-location','legacy-review',true,'synthetic-admin')
                """);
        service.cleanup();
        assertNull(jdbc.queryForObject("select location_title from google_review_connection where restaurant_id=1", String.class));
        assertNull(jdbc.queryForObject("select total_reviews from google_review_connection where restaurant_id=1", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from google_review_selection", Integer.class));
        assertFalse(service.settings().enabled());
        mvc.perform(patch(ADMIN_ROOT + "/" + "a".repeat(43) + "/publication").with(user("admin").roles("ADMIN"))
                        .with(csrf()).contentType("application/json").content("{\"featured\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(ADMIN_ROOT + "/display-settings").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content("{\"enabled\":true,\"maximum\":3,\"ordering\":\"ROTATE\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get(PUBLIC)).andExpect(status().isOk()).andExpect(jsonPath("$.reviews").isEmpty())
                .andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(get(ADMIN_ROOT + "/preview").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reviews").isEmpty());
    }

    @Test void respectsFreshnessAndDoesNotReuseCompletedPages() {
        connected();
        when(google.reviews("access", LOCATION, RECENT, "")).thenReturn(
                page("First", "", time.get().plusSeconds(5), false), page("Fresh", "", Instant.EPOCH, true));
        assertEquals(5000, service.reviews(RECENT, "").displayForMs());
        assertEquals(429, reject(() -> service.reviews(RECENT, "")));
        advance(6);
        var fresh = service.reviews(RECENT, "");
        assertEquals(30_000, fresh.displayForMs());
        assertEquals("Fresh", fresh.reviews().getFirst().comment());
        verify(google, times(2)).reviews("access", LOCATION, RECENT, "");
    }

    @Test void cursorsAreBoundToGenerationOrderAndExpiry() {
        connected();
        String cursor = service.reviews(RECENT, "").nextCursor();
        assertEquals(409, reject(() -> service.reviews(HIGHEST, cursor)));
        assertEquals(409, reject(() -> service.reviews(RECENT, cursor + "invalid")));
        advance(601);
        assertEquals(409, reject(() -> service.reviews(RECENT, cursor)));
        String replacement = service.reviews(RECENT, "").nextCursor();
        String secondLocation = "accounts/11/locations/33";
        when(google.locations("access")).thenReturn(new GoogleBusinessClient.LocationListing(
                List.of(new GoogleBusinessClient.Location(secondLocation, "Other", "", null)), Instant.MAX));
        service.location(secondLocation);
        assertEquals(409, reject(() -> service.reviews(RECENT, replacement)));
        verify(google, times(2)).reviews(anyString(), anyString(), any(), anyString());
        assertTrue(service.disconnect());
        assertEquals("DISCONNECTED", service.status(owner).state());
        assertEquals(409, reject(() -> service.reviews(RECENT, "")));
        verify(google).revoke("private-refresh");
    }

    @Test void concurrentIdenticalReadsCoalesceAndDifferentReadIsThrottled() throws Exception {
        checkConcurrent(false);
    }

    @Test void restrictedResponseIsOnlyDeliveredToTheInitiatingRequest() throws Exception {
        checkConcurrent(true);
    }

    private void checkConcurrent(boolean viewOnly) throws Exception {
        connected();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(google.reviews("access", LOCATION, RECENT, "")).thenAnswer(call -> {
            entered.countDown();
            assertTrue(release.await(8, TimeUnit.SECONDS));
            return page("First", "", viewOnly ? Instant.EPOCH : Instant.MAX, viewOnly);
        });
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        var joining = new java.util.concurrent.CompletableFuture<Object>();
        var joiner = Thread.ofPlatform().unstarted(() -> {
            try { joining.complete(service.reviews(RECENT, "")); }
            catch (ResponseStatusException failure) { joining.complete(failure.getStatusCode().value()); }
        });
        try {
            var original = executor.submit(() -> service.reviews(RECENT, ""));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(429, reject(() -> service.reviews(HIGHEST, "")));
            joiner.start();
            for (int i = 0; i < 250 && joiner.getState() != Thread.State.TIMED_WAITING; i++) Thread.sleep(10);
            assertEquals(Thread.State.TIMED_WAITING, joiner.getState());
            release.countDown();
            assertEquals("First", original.get(5, TimeUnit.SECONDS).reviews().getFirst().comment());
            Object follower = joining.get(5, TimeUnit.SECONDS);
            if (viewOnly) assertEquals(429, follower);
            else assertEquals("First", assertInstanceOf(GoogleReviewsService.Page.class, follower).reviews().getFirst().comment());
            verify(google, times(1)).reviews(anyString(), anyString(), any(), anyString());
        } finally {
            release.countDown();
            executor.shutdownNow();
            joiner.join(5000);
        }
    }

    @Test void credentialRotationSurvivesProviderFailureAndUnauthorizedGetsOneRenewal() {
        connected();
        when(google.refresh("private-refresh")).thenReturn(new GoogleBusinessClient.Token("new", "rotated", 3600));
        when(google.reviews("new", LOCATION, RECENT, ""))
                .thenThrow(new GoogleBusinessClient.Failure("Unauthorized", false, true));
        when(google.refresh("rotated")).thenReturn(new GoogleBusinessClient.Token("retried", null, 3600));
        when(google.reviews("retried", LOCATION, RECENT, ""))
                .thenThrow(new GoogleBusinessClient.Failure("Unavailable", false));
        assertEquals(502, reject(() -> service.reviews(RECENT, "")));
        assertNull(service.status(owner).lastSuccess());
        String stored = jdbc.queryForObject("select refresh_credential from google_review_connection where restaurant_id=1", String.class);
        assertEquals("rotated", cipher.decrypt("google-reviews:restaurant:1", stored));
        verify(google).refresh("rotated");
        advance(3601);
        when(google.refresh("rotated")).thenThrow(new GoogleBusinessClient.Failure("Expired", true));
        assertEquals(409, reject(() -> service.reviews(RECENT, "")));
        assertEquals("EXPIRED", service.status(owner).state());
    }

    @Test void disabledIntegrationHidesProviderDataAndDoesNotCallGoogle() {
        connected();
        clearInvocations(google);
        var disabled = new GoogleReviewsService(jdbc, transactions, google, cipher, clock, false);
        assertEquals("DISABLED", disabled.status(owner).configurationStatus());
        assertNull(disabled.status(owner).location());
        assertEquals(503, reject(() -> disabled.reviews(RECENT, "")));
        assertFalse(disabled.feed().enabled());
        verifyNoInteractions(google);
    }

    @Test void databaseWriteFailureDoesNotDeliverProviderPage() {
        connected();
        service.reviews(RECENT, "");
        Instant success = service.status(owner).lastSuccess();
        advance(2);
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
            assertEquals(503, reject(() -> service.reviews(RECENT, "")));
            assertEquals("ERROR", service.status(owner).state());
            assertEquals(success, service.status(owner).lastSuccess());
        } finally {
            jdbc.execute("drop trigger if exists reject_synthetic_review_snapshot on google_review_connection");
            jdbc.execute("drop function reject_synthetic_review_snapshot()");
        }
    }

    private static int reject(org.junit.jupiter.api.function.Executable action) {
        return assertThrows(ResponseStatusException.class, action).getStatusCode().value();
    }

    private void connected() {
        assertTrue(service.callback(start(owner), "test-code"));
        service.finish(owner);
        service.location(LOCATION);
    }

    private String bearer() {
        return "Bearer " + jwt.issue(sessions.findById(owner).orElseThrow().getUser(), owner);
    }

    private void advance(long seconds) { time.updateAndGet(now -> now.plusSeconds(seconds)); }

    private static GoogleBusinessClient.ReviewPage page(String comment, String token, Instant deadline, boolean viewOnly) {
        return new GoogleBusinessClient.ReviewPage(List.of(
                new GoogleBusinessClient.Review("one", "Synthetic reviewer", 5, comment, JAN, JAN, "")),
                482, 4.599999904632568, token, deadline, viewOnly);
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
