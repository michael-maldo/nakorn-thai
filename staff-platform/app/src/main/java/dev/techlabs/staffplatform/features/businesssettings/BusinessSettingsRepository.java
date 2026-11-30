package dev.techlabs.staffplatform.features.businesssettings;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import dev.techlabs.staffplatform.identity.data.SessionManager;

/** Async boundary; fake implementations belong only in test source sets. */
public interface BusinessSettingsRepository {
  String sessionKey();
  AutoCloseable observeSession(Runnable listener);
  CompletableFuture<BusinessSettingsApi.Snapshot> load(String key);
  CompletableFuture<BusinessSettingsApi.Snapshot> save(String key,
      BusinessSettingsApi.Snapshot baseline, Map<String, String> fields);

  final class Backend implements BusinessSettingsRepository {
    private final SessionManager sessions;
    public Backend(SessionManager sessions) { this.sessions = sessions; }
    public String sessionKey() { return sessions.adminSessionKey(); }
    public AutoCloseable observeSession(Runnable listener) { return sessions.observe(listener); }
    public CompletableFuture<BusinessSettingsApi.Snapshot> load(String key) {
      return sessions.authorized(key, (api, bearer) -> BusinessSettingsApi.decode(
          api.protectedJson(BusinessSettingsApi.PATH, BusinessSettingsApi.CSRF, bearer, null,
              () -> key.equals(sessions.adminSessionKey()))));
    }
    public CompletableFuture<BusinessSettingsApi.Snapshot> save(String key,
        BusinessSettingsApi.Snapshot baseline, Map<String, String> fields) {
      return sessions.authorized(key, (api, bearer) -> BusinessSettingsApi.decode(
          api.protectedJson(BusinessSettingsApi.PATH + "/SETTINGS", BusinessSettingsApi.CSRF,
              bearer, BusinessSettingsApi.update(baseline, fields), () -> key.equals(sessions.adminSessionKey()))));
    }
  }
}
