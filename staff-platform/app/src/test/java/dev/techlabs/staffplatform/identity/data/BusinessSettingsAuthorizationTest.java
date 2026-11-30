package dev.techlabs.staffplatform.identity.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.businesssettings.*;
import dev.techlabs.staffplatform.shared.network.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import static org.junit.Assert.*;

public class BusinessSettingsAuthorizationTest {
  private FakeAuthBackend auth;
  private SessionManager sessions;
  private final AtomicInteger io = new AtomicInteger();
  private CountDownLatch entered, release;
  private volatile boolean reject;
  private static JsonObject response() {
    JsonObject response = new JsonObject(), row = new JsonObject(), fields = new JsonObject();
    row.addProperty("version", 1);
    for (String key : BusinessSettingsApi.KEYS) fields.addProperty(key, BusinessSettingsApi.text(key) ? "" : "false");
    row.add("fields", fields); response.add("SETTINGS", row); return response;
  }
  @Before public void setup() throws Exception {
    auth = new FakeAuthBackend();
    AuthBackend backend = new AuthBackend() {
      public Session login(String u, String p) throws IOException { return auth.login(u,p); }
      public Session refresh() throws IOException { return auth.refresh(); }
      public Session.User me(String token) throws IOException { return auth.me(token); }
      public void logout() throws IOException { auth.logout(); }
      public boolean hasRefresh() { return auth.hasRefresh(); }
      public void clearCredentials() { auth.clearCredentials(); }
      public JsonObject protectedJson(String path, String csrf, String bearer, JsonObject body,
          java.util.function.BooleanSupplier allowed) throws IOException {
        if (!allowed.getAsBoolean()) throw new ApiFailure(401, "Changed");
        assertEquals("Bearer fake-access-token", bearer);
        io.incrementAndGet();
        if (entered != null) entered.countDown();
        if (release != null) try { if (!release.await(3,TimeUnit.SECONDS)) throw new IOException("Timeout"); }
          catch (InterruptedException e) { throw new IOException(e); }
        if (reject) throw new ApiFailure(401,"Revoked");
        return response();
      }
    };
    sessions = new SessionManager(() -> backend, new FakeAuthBackend.Flags()); sessions.start();
    await(() -> !sessions.state().busy);
  }
  private void login() throws Exception {
    sessions.login("test-admin", "test-password"); await(() -> !sessions.state().busy);
  }
  @After public void cleanup() { if (release != null) release.countDown(); sessions.close(); }
  private static void await(java.util.function.BooleanSupplier condition) throws Exception {
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
    while (!condition.getAsBoolean() && System.nanoTime() < end) Thread.sleep(5);
    assertTrue(condition.getAsBoolean());
  }
  @Test public void unauthenticatedLoadAndSaveMakeNoSettingsIo() throws Exception {
    BusinessSettingsRepository repo = new BusinessSettingsRepository.Backend(sessions);
    assertTrue(repo.load(null).isCompletedExceptionally());
    assertTrue(repo.save(null, new BusinessSettingsApi.Snapshot(1,Collections.emptyMap()),
        Collections.emptyMap()).isCompletedExceptionally());
    assertEquals(0,io.get());
  }
  @Test public void nonAdminCannotLoad() throws Exception {
    auth.role = "FOH"; login();
    assertNull(sessions.adminSessionKey());
    assertTrue(new BusinessSettingsRepository.Backend(sessions).load(null).isCompletedExceptionally());
    assertEquals(0,io.get());
  }
  @Test public void verifiedAdminCanLoadAndSaveThroughSameSession() throws Exception {
    login(); BusinessSettingsRepository repo = new BusinessSettingsRepository.Backend(sessions);
    String key = repo.sessionKey();
    BusinessSettingsApi.Snapshot first = repo.load(key).get(3,TimeUnit.SECONDS);
    assertEquals(16,first.fields.size());
    assertEquals(1,repo.save(key,first,first.fields).get(3,TimeUnit.SECONDS).version);
    assertEquals(2,io.get());
  }
  @Test public void logoutWhileSavingRejectsLateAuthoritativeResponse() throws Exception {
    login(); BusinessSettingsRepository repo = new BusinessSettingsRepository.Backend(sessions);
    entered = new CountDownLatch(1); release = new CountDownLatch(1);
    CompletableFuture<?> pending = repo.save(repo.sessionKey(), BusinessSettingsApi.decode(response()),
        BusinessSettingsApi.decode(response()).fields);
    assertTrue(entered.await(3,TimeUnit.SECONDS)); sessions.logout(); release.countDown();
    try { pending.get(3,TimeUnit.SECONDS); fail("Stale response"); } catch (ExecutionException expected) {}
    await(() -> !sessions.state().busy); assertNull(repo.sessionKey());
    assertEquals(1,io.get());
  }
  @Test public void rejectedProtectedRequestDelegatesToSessionValidation() throws Exception {
    login(); reject = true; auth.revoked = true;
    try { new BusinessSettingsRepository.Backend(sessions).load(sessions.adminSessionKey())
        .get(3,TimeUnit.SECONDS); fail("Revoked"); } catch (ExecutionException expected) {}
    await(() -> sessions.state().status == SessionManager.Status.LOGIN_REQUIRED);
    assertNull(sessions.adminSessionKey()); assertEquals(1,io.get());
  }
  @Test public void logoutBeforeQueuedOperationPreventsIo() throws Exception {
    login(); String key = sessions.adminSessionKey(); sessions.logout();
    assertTrue(new BusinessSettingsRepository.Backend(sessions).load(key).isCompletedExceptionally());
    assertEquals(0,io.get());
  }
}
