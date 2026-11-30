package dev.techlabs.staffplatform.features.paypal;

import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

public interface PayPalSettingsRepository {
  String sessionKey();
  AutoCloseable observeSession(Runnable listener);
  CompletableFuture<PayPalSettingsApi.Snapshot> load(String key);
  /** Implementations must copy the replacement immediately; the caller wipes its buffer on return. */
  CompletableFuture<PayPalSettingsApi.Snapshot> save(String key, long version, String environment,
      String clientId, char[] replacement, boolean clear);
  CompletableFuture<PayPalSettingsApi.Diagnostic> test(String key, long version);

  final class Backend implements PayPalSettingsRepository {
    private final SessionManager sessions;
    public Backend(SessionManager sessions) { this.sessions = sessions; }
    public String sessionKey() { return sessions.adminSessionKey(); }
    public AutoCloseable observeSession(Runnable listener) { return sessions.observe(listener); }
    public CompletableFuture<PayPalSettingsApi.Snapshot> load(String key) {
      return sessions.authorized(key, (api, bearer) -> PayPalSettingsApi.decode(
          api.protectedJson(PayPalSettingsApi.PATH, PayPalSettingsApi.CSRF,bearer,null,
              () -> key.equals(sessionKey()))));
    }
    public CompletableFuture<PayPalSettingsApi.Snapshot> save(String key, long version, String environment,
        String clientId, char[] replacement, boolean clear) {
      final char[] owned = replacement.clone();
      CompletableFuture<PayPalSettingsApi.Snapshot> future = sessions.authorized(key, (api, bearer) -> {
        JsonObject body = PayPalSettingsApi.update(version,environment,clientId,owned,clear);
        Arrays.fill(owned,'\0');
        try {
          return PayPalSettingsApi.decode(api.protectedJson(PayPalSettingsApi.PATH + "/PAYPAL",
              PayPalSettingsApi.CSRF,bearer,body,() -> key.equals(sessionKey())));
        } finally { body.remove("secrets"); }
      });
      return future.whenComplete((data,failure) -> Arrays.fill(owned,'\0'));
    }
    public CompletableFuture<PayPalSettingsApi.Diagnostic> test(String key, long version) {
      return sessions.authorized(key, (api,bearer) -> {
        JsonObject body = new JsonObject(); body.addProperty("version",version);
        return PayPalSettingsApi.diagnostic(api.protectedPost(PayPalSettingsApi.PATH + "/PAYPAL/test",
            PayPalSettingsApi.CSRF,bearer,body,() -> key.equals(sessionKey())));
      });
    }
  }
}
