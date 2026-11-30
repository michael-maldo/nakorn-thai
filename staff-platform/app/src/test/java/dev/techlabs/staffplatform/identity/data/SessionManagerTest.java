package dev.techlabs.staffplatform.identity.data;

import dev.techlabs.staffplatform.printing.auth.*;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import org.junit.*;
import static org.junit.Assert.*;

public class SessionManagerTest {
  private static final class TestClock extends Clock {
    final AtomicLong now = new AtomicLong(System.currentTimeMillis());
    public ZoneId getZone() { return ZoneOffset.UTC; }
    public Clock withZone(ZoneId zone) { return this; }
    public Instant instant() { return Instant.ofEpochMilli(now.get()); }
  }
  private final TestClock clock = new TestClock();
  private final FakeAuthBackend backend = new FakeAuthBackend(clock);
  private final FakeAuthBackend.Flags flags = new FakeAuthBackend.Flags();
  private SessionManager manager;
  @Before public void setup() {
    manager = new SessionManager(() -> backend, flags, Executors.newSingleThreadExecutor(),
        Executors.newSingleThreadScheduledExecutor(), clock);
  }
  @After public void cleanup() { manager.close(); }
  private void start() { manager.start(); await(() -> !manager.state().busy); }
  private void login() {
    start(); manager.login("test-admin", "test-password");
    await(() -> !manager.state().busy);
    assertTrue(manager.state().message, manager.isAdmin());
  }
  private static void await(BooleanSupplier ready) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (!ready.getAsBoolean() && System.nanoTime() < deadline)
      try { Thread.sleep(5); } catch (InterruptedException e) { throw new AssertionError(e); }
    assertTrue("Operation did not finish", ready.getAsBoolean());
  }
  @Test public void noStoredCookieRequiresLoginWithoutNetwork() {
    start(); assertEquals(SessionManager.Status.LOGIN_REQUIRED, manager.state().status);
    assertFalse(manager.isAdmin()); assertEquals(0, backend.checks.get()); assertEquals(0, backend.refreshes.get());
  }
  @Test public void successfulAdminLoginUsesAuthoritativeIdentity() {
    login(); assertEquals(1, backend.logins.get()); assertEquals(1, backend.checks.get());
    assertEquals("test-admin", manager.state().username); assertNotNull(manager.adminSessionKey());
  }
  @Test public void invalidCredentialsNeverAuthorize() {
    start(); manager.login("test-admin", "incorrect"); await(() -> !manager.state().busy);
    assertFalse(manager.isAdmin()); assertEquals("Invalid username or password.", manager.state().message);
  }
  @Test public void authoritativeNonAdminOverridesLoginRole() {
    backend.role = "FOH"; start(); manager.login("test-admin", "test-password"); await(() -> !manager.state().busy);
    assertFalse(manager.isAdmin()); assertEquals(1, backend.logouts.get()); assertFalse(backend.refreshPresent);
  }
  @Test public void disabledAccountCannotAuthorize() {
    backend.enabled = false; start(); manager.login("test-admin", "test-password"); await(() -> !manager.state().busy);
    assertFalse(manager.isAdmin());
  }
  @Test public void networkLoginFailureIsNotAuthorizationSuccess() {
    start(); backend.offline = true; manager.login("test-admin", "test-password"); await(() -> !manager.state().busy);
    assertFalse(manager.isAdmin()); assertEquals(0, backend.clears.get());
    assertTrue(manager.state().message.contains("unavailable"));
  }
  @Test public void restorationRotatesCookieAndValidatesMe() {
    backend.refreshPresent = true; start();
    assertTrue(manager.isAdmin()); assertEquals(1, backend.refreshes.get()); assertEquals(1, backend.checks.get());
  }
  @Test public void expiredAccessRevokesLeaseAndRefreshRestoresNewIncarnation() {
    login();
    PrinterAuthorization authorization = new SessionPrinterAuthorization(manager);
    PrinterAccess.Lease old = PrinterAccess.acquire(authorization, PrinterAuthorization.Operation.PRINT);
    clock.now.addAndGet(901000); manager.expireIfNeeded();
    assertFalse(manager.isAdmin()); assertFalse(old.valid());
    manager.retry(); await(() -> !manager.state().busy);
    assertTrue(manager.isAdmin()); assertEquals(1, backend.refreshes.get()); assertFalse(old.valid());
  }
  @Test public void revokedSessionClearsCredentialsAfterDefinitiveInvalidation() {
    login(); backend.revoked = true; manager.revalidate(); await(() -> !manager.state().busy);
    assertFalse(manager.isAdmin()); assertFalse(backend.refreshPresent); assertTrue(backend.clears.get() > 0);
    assertEquals(SessionManager.Status.LOGIN_REQUIRED, manager.state().status);
  }
  @Test public void networkValidationErrorRetainsRecoverableCredentialButDeniesAccess() {
    login(); String previous = manager.adminSessionKey();
    backend.offline = true; manager.revalidate(); await(() -> !manager.state().busy);
    assertFalse(manager.isAdmin()); assertTrue(backend.refreshPresent); assertEquals(0, backend.clears.get());
    assertEquals(SessionManager.Status.UNVERIFIED, manager.state().status);
    backend.offline = false; manager.retry(); await(() -> !manager.state().busy);
    assertTrue(manager.isAdmin()); assertNotEquals(previous, manager.adminSessionKey());
  }
  @Test public void logoutImmediatelyRevokesPrintersAndClearsOnSuccess() {
    login();
    SessionPrinterAuthorization authorization = new SessionPrinterAuthorization(manager);
    PrinterAccess.Lease lease = PrinterAccess.acquire(authorization, PrinterAuthorization.Operation.CONNECT);
    AtomicInteger revoked = new AtomicInteger();
    lease.onRevoked(revoked::incrementAndGet);
    manager.logout(); assertFalse(manager.isAdmin()); assertFalse(lease.valid());
    await(() -> !manager.state().busy);
    assertTrue(revoked.get() > 0); assertFalse(backend.refreshPresent); assertFalse(flags.logout);
  }
  @Test public void delayedLoginCannotRestoreAccessAfterLogout() throws Exception {
    start(); backend.loginEntered = new CountDownLatch(1); backend.releaseLogin = new CountDownLatch(1);
    manager.login("test-admin", "test-password");
    assertTrue(backend.loginEntered.await(2, TimeUnit.SECONDS));
    manager.logout(); backend.releaseLogin.countDown();
    await(() -> !manager.state().busy);
    assertFalse(manager.isAdmin()); assertFalse(backend.refreshPresent); assertEquals(1, backend.logouts.get());
  }
  @Test public void failedLogoutIsPersistentlyPendingAndCanBeRetried() {
    login(); backend.logoutOffline = true; manager.logout(); await(() -> !manager.state().busy);
    assertEquals(SessionManager.Status.LOGOUT_PENDING, manager.state().status);
    assertTrue(flags.logout); assertTrue(backend.refreshPresent); assertFalse(manager.isAdmin());
    manager.close();
    manager = new SessionManager(() -> backend, flags); manager.start(); await(() -> !manager.state().busy);
    assertEquals(SessionManager.Status.LOGOUT_PENDING, manager.state().status);
    backend.logoutOffline = false; manager.retry(); await(() -> !manager.state().busy);
    assertFalse(flags.logout); assertFalse(backend.refreshPresent);
  }
  @Test public void roleChangeRevokesAllPrinterPermissions() {
    login(); backend.role = "BOH"; manager.revalidate(); await(() -> !manager.state().busy);
    SessionPrinterAuthorization a = new SessionPrinterAuthorization(manager);
    for (PrinterAuthorization.Operation op : PrinterAuthorization.Operation.values()) assertNull(a.sessionKey(op));
  }
  @Test public void accountVersionChangeInvalidatesOldIncarnation() {
    login(); String old = manager.adminSessionKey(); backend.version++;
    manager.revalidate(); await(() -> !manager.state().busy);
    assertTrue(manager.isAdmin()); assertNotEquals(old, manager.adminSessionKey());
  }
  @Test public void logoutDuringPrinterJournalClosesFakeConnectionBeforeSend() {
    login();
    AtomicInteger sends = new AtomicInteger(), closes = new AtomicInteger();
    ScheduledExecutorService deadline = Executors.newSingleThreadScheduledExecutor();
    try {
      dev.techlabs.staffplatform.printing.diagnostics.PrinterDiagnostics diagnostics =
          new dev.techlabs.staffplatform.printing.diagnostics.PrinterDiagnostics(profile ->
              new dev.techlabs.staffplatform.printing.connection.PrinterConnection() {
                public void send(byte[] bytes) { sends.incrementAndGet(); }
                public void close() { closes.incrementAndGet(); }
              }, Runnable::run, deadline, 1000, new SessionPrinterAuthorization(manager));
      dev.techlabs.staffplatform.printing.model.PrinterProfile profile =
          new dev.techlabs.staffplatform.printing.model.PrinterProfile();
      profile.name = "Fake"; profile.endpoint = "192.0.2.1";
      profile.driver = "escpos"; profile.compatibilityConfirmed = true;
      diagnostics.run(profile, true, () -> true, message -> manager.logout(), message -> {});
      assertEquals(0, sends.get()); assertEquals(1, closes.get());
      assertFalse(manager.isAdmin());
      await(() -> !manager.state().busy);
    } finally { deadline.shutdownNow(); }
  }

  @Test public void allPrinterOperationsAreGrantedOnlyForVerifiedAdmin() {
    SessionPrinterAuthorization a = new SessionPrinterAuthorization(manager);
    for (PrinterAuthorization.Operation op : PrinterAuthorization.Operation.values()) assertNull(a.sessionKey(op));
    login();
    for (PrinterAuthorization.Operation op : PrinterAuthorization.Operation.values()) assertNotNull(a.sessionKey(op));
  }
}
