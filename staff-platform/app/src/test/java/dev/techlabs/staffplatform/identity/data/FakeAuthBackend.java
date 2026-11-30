package dev.techlabs.staffplatform.identity.data;

import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Test-only backend. No network, real credentials, or printer connections. */
public final class FakeAuthBackend implements AuthBackend {
  public static final class Flags implements SessionFlags {
    public volatile boolean logout, uncertain;
    public boolean logoutPending() { return logout; }
    public void logoutPending(boolean value) { logout = value; }
    public boolean refreshUncertain() { return uncertain; }
    public void refreshUncertain(boolean value) { uncertain = value; }
  }
  public final AtomicInteger logins = new AtomicInteger(), refreshes = new AtomicInteger(),
      checks = new AtomicInteger(), logouts = new AtomicInteger(), clears = new AtomicInteger();
  public volatile boolean refreshPresent, offline, revoked, logoutOffline;
  public volatile String role = "ADMIN";
  public volatile boolean enabled = true;
  public volatile long version = 1;
  public volatile CountDownLatch loginEntered, releaseLogin;
  private final Clock clock;
  public FakeAuthBackend() { this(Clock.systemUTC()); }
  public FakeAuthBackend(Clock clock) { this.clock = clock; }
  public Session response() {
    Session s = new Session(); s.accessToken = "fake-access-token";
    s.expiresAt = clock.instant().plusSeconds(900).toString();
    s.user = user(); s.user.role = "ADMIN"; // Deliberately cannot be trusted in lieu of /me.
    return s;
  }
  public Session.User user() {
    Session.User u = new Session.User();
    u.id = "00000000-0000-0000-0000-000000000001"; u.username = "test-admin";
    u.role = role; u.enabled = enabled; u.version = version; return u;
  }
  public Session login(String username, String password) throws IOException {
    logins.incrementAndGet();
    if (loginEntered != null) loginEntered.countDown();
    if (releaseLogin != null) try { releaseLogin.await(5, TimeUnit.SECONDS); }
    catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Cancelled"); }
    if (offline) throw new IOException("Offline");
    if (!username.equals("test-admin") || !password.equals("test-password"))
      throw new ApiFailure(401, "Invalid credentials");
    refreshPresent = true; return response();
  }
  public Session refresh() throws IOException {
    refreshes.incrementAndGet();
    if (offline) throw new IOException("Offline");
    if (!refreshPresent || revoked) { refreshPresent = false; throw new ApiFailure(401, "Expired"); }
    return response();
  }
  public Session.User me(String token) throws IOException {
    checks.incrementAndGet();
    if (offline) throw new IOException("Offline");
    if (revoked) throw new ApiFailure(401, "Revoked");
    return user();
  }
  public void logout() throws IOException {
    logouts.incrementAndGet();
    if (logoutOffline) throw new IOException("Offline");
    clearCredentials();
  }
  public boolean hasRefresh() { return refreshPresent; }
  public void clearCredentials() { clears.incrementAndGet(); refreshPresent = false; }
}
