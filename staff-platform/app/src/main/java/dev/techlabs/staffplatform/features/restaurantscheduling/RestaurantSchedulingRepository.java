package dev.techlabs.staffplatform.features.restaurantscheduling;

import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.util.concurrent.CompletableFuture;

/** Each versioned mutation is followed by an authoritative reload, never automatically replayed. */
public interface RestaurantSchedulingRepository {
  String sessionKey();
  AutoCloseable observeSession(Runnable listener);
  CompletableFuture<RestaurantSchedulingApi.Snapshot> load(String key);
  CompletableFuture<RestaurantSchedulingApi.Snapshot> mutate(String key, String method, String suffix, JsonObject body);

  final class Backend implements RestaurantSchedulingRepository {
    private final SessionManager sessions;
    public Backend(SessionManager sessions) { this.sessions = sessions; }
    public String sessionKey() { return sessions.adminSessionKey(); }
    public AutoCloseable observeSession(Runnable listener) { return sessions.observe(listener); }
    public CompletableFuture<RestaurantSchedulingApi.Snapshot> load(String key) {
      return sessions.authorized(key, (api, bearer) -> RestaurantSchedulingApi.decode(api.protectedJson(
          RestaurantSchedulingApi.PATH + "/schedule", RestaurantSchedulingApi.CSRF, bearer, null,
          () -> key.equals(sessions.adminSessionKey()))));
    }
    public CompletableFuture<RestaurantSchedulingApi.Snapshot> mutate(String key, String method, String suffix, JsonObject body) {
      // Only scheduling routes built by the ViewModel may enter this repository.
      if (!suffix.matches("/settings|/(hours|closed-dates)(/[0-9a-fA-F-]{36}(\\?version=[0-9]+)?)?")) {
        CompletableFuture<RestaurantSchedulingApi.Snapshot> failed = new CompletableFuture<>();
        failed.completeExceptionally(new IllegalArgumentException("Invalid scheduling path.")); return failed;
      }
      return sessions.authorized(key, (api, bearer) -> {
        String path = RestaurantSchedulingApi.PATH + suffix;
        java.util.function.BooleanSupplier allowed = () -> key.equals(sessions.adminSessionKey());
        switch (method) {
          case "PUT": api.protectedJson(path, RestaurantSchedulingApi.CSRF, bearer, body, allowed); break;
          case "POST": api.protectedPost(path, RestaurantSchedulingApi.CSRF, bearer, body, allowed); break;
          case "DELETE": api.protectedDelete(path, RestaurantSchedulingApi.CSRF, bearer, allowed); break;
          default: throw new IllegalArgumentException("Unsupported scheduling operation.");
        }
        if (!allowed.getAsBoolean()) throw new dev.techlabs.staffplatform.shared.network.ApiFailure(401, "Session changed.");
        return RestaurantSchedulingApi.decode(api.protectedJson(RestaurantSchedulingApi.PATH + "/schedule",
            RestaurantSchedulingApi.CSRF, bearer, null, allowed));
      });
    }
  }
}
