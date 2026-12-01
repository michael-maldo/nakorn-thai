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
  public final AtomicInteger orderWrites = new AtomicInteger();
  public volatile boolean orderWritesEnabled, rejectOrderWrites;
  public volatile String orderFixture = "[]", reservationFixture = "[]";
  public volatile String timekeepingFixture = "{\"entries\":[],\"page\":0,\"size\":25,\"totalElements\":0,\"completedSeconds\":0,\"openShiftCount\":0}";
  public volatile String staffFixture = "[]";
  public final AtomicInteger reservationWrites = new AtomicInteger(), timekeepingWrites = new AtomicInteger();
  public volatile boolean fixtureOpen, timekeepingFail;
  public final dev.techlabs.staffplatform.auth.FakeGoogleReviewsApi google =
      new dev.techlabs.staffplatform.auth.FakeGoogleReviewsApi();
  public final dev.techlabs.staffplatform.auth.FakeTestimonialsApi testimonials =
      new dev.techlabs.staffplatform.auth.FakeTestimonialsApi();
  @Override public com.google.gson.JsonObject protectedJson(String path,String csrf,String bearer,
      com.google.gson.JsonObject body,java.util.function.BooleanSupplier allowed)throws IOException {
    if (!allowed.getAsBoolean()) throw new ApiFailure(401,"Session changed.");
    if (google.handles(path)) return google.readOrPut(path, body);
    if (testimonials.handles(path)) return testimonials.request(path, body);
    if (path.matches("api/staff/orders/[^/]+")) {
      String orderId = path.substring("api/staff/orders/".length());
      for (var entry : com.google.gson.JsonParser.parseString(orderFixture).getAsJsonArray()) {
        var order = entry.getAsJsonObject();
        if (orderId.equals(order.get("id").getAsString())) return order;
      }
      throw new ApiFailure(404, "Fixture order missing");
    }
    if (path.contains("/audit?"))
      return com.google.gson.JsonParser.parseString("{\"entries\":[],\"totalElements\":0}").getAsJsonObject();
    if (path.startsWith("api/staff/timekeeping/entries?staffUserId="))
      return com.google.gson.JsonParser.parseString("{\"openShiftCount\":"+(fixtureOpen?1:0)+"}").getAsJsonObject();
    if (path.startsWith("api/staff/timekeeping/entries?")){
      if(timekeepingFail)throw new IOException("Fixture offline");
      return com.google.gson.JsonParser.parseString(timekeepingFixture).getAsJsonObject();
    }
    if (!path.equals("api/restaurant/availability")) throw new IOException("Unexpected fixture request.");
    return com.google.gson.JsonParser.parseString("{\"timezone\":\"Australia/Melbourne\"}").getAsJsonObject();
  }
  @Override public com.google.gson.JsonObject protectedPatch(String path,String csrf,String bearer,
      com.google.gson.JsonObject body,java.util.function.BooleanSupplier allowed)throws IOException {
    if (!allowed.getAsBoolean()) throw new ApiFailure(401,"Session changed.");
    if (google.handles(path)) return google.publish(body);
    if(path.startsWith("api/staff/timekeeping/entries/")){timekeepingWrites.incrementAndGet();return com.google.gson.JsonParser.parseString("{\"id\":\"00000000-0000-0000-0000-000000000003\",\"clockIn\":\"2030-01-01T00:00:00Z\"}").getAsJsonObject();}
    if (orderWritesEnabled && path.matches("api/staff/orders/[^/]+/status")) {
      orderWrites.incrementAndGet();
      if (rejectOrderWrites) throw new ApiFailure(409, "Fixture order changed");
      var orders = com.google.gson.JsonParser.parseString(orderFixture).getAsJsonArray();
      for (var element : orders) {
        var order = element.getAsJsonObject();
        if (!path.contains(order.get("id").getAsString())) continue;
        order.addProperty("status", body.get("status").getAsString());
        order.addProperty("version", order.get("version").getAsLong() + 1);
        orderFixture = orders.toString();
        return null;
      }
      throw new ApiFailure(404, "Fixture order missing");
    }
    if (!path.startsWith("api/staff/reservations/")) throw new IOException("Unexpected fixture write.");
    reservationWrites.incrementAndGet();return null;
  }
  @Override public com.google.gson.JsonObject protectedPost(String path,String csrf,String bearer,
      com.google.gson.JsonObject body,java.util.function.BooleanSupplier allowed)throws IOException {
    if (allowed.getAsBoolean() && google.handles(path)) return google.post(path, body);
    if (allowed.getAsBoolean() && testimonials.handles(path)) return testimonials.request(path, body);
    if (!allowed.getAsBoolean() || !path.startsWith("api/staff/timekeeping/"))throw new IOException("Unexpected fixture write.");
    timekeepingWrites.incrementAndGet();
    if(path.endsWith("clock-in"))fixtureOpen=true;
    if(path.endsWith("clock-out"))fixtureOpen=false;
    return com.google.gson.JsonParser.parseString("{\"id\":\"00000000-0000-0000-0000-000000000003\",\"clockIn\":\"2030-01-01T00:00:00Z\"}").getAsJsonObject();
  }
  @Override public com.google.gson.JsonArray protectedArray(String path, String bearer,
      java.util.function.BooleanSupplier allowed) throws IOException {
    if (!allowed.getAsBoolean()) throw new ApiFailure(401, "Session changed.");
    if (path.equals("api/identity/users"))
      return com.google.gson.JsonParser.parseString(staffFixture).getAsJsonArray();
    if (path.startsWith("api/staff/reservations?date="))
      return com.google.gson.JsonParser.parseString(reservationFixture).getAsJsonArray();
    if (!"api/staff/foh/orders?history=false".equals(path)) throw new IOException("Unexpected fixture request");
    return com.google.gson.JsonParser.parseString(orderFixture).getAsJsonArray();
  }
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
