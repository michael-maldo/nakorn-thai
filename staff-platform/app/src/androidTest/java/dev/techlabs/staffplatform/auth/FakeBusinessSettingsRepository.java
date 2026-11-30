package dev.techlabs.staffplatform.auth;

import dev.techlabs.staffplatform.features.businesssettings.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Instrumentation-only in-memory settings. Cannot contact a backend or notification provider. */
public final class FakeBusinessSettingsRepository implements BusinessSettingsRepository {
  private final SessionManager sessions;
  public volatile int reads, writes;
  public volatile boolean failLoad, failSave;
  public Map<String,String> saved = new LinkedHashMap<>();
  private long version = 1;
  public FakeBusinessSettingsRepository(SessionManager sessions) {
    this.sessions = sessions;
    for (String key : BusinessSettingsApi.KEYS) saved.put(key, BusinessSettingsApi.text(key) ? "" : "false");
    saved.put("payAtRestaurantEnabled", "true");
  }
  public String sessionKey() { return sessions.adminSessionKey(); }
  public AutoCloseable observeSession(Runnable listener) { return sessions.observe(listener); }
  public CompletableFuture<BusinessSettingsApi.Snapshot> load(String key) {
    reads++;
    if (key == null || !key.equals(sessionKey()) || failLoad)
      return failure("Fake retrieval unavailable");
    return CompletableFuture.completedFuture(new BusinessSettingsApi.Snapshot(version, saved));
  }
  public CompletableFuture<BusinessSettingsApi.Snapshot> save(String key, BusinessSettingsApi.Snapshot baseline,
      Map<String,String> fields) {
    writes++;
    if (key == null || !key.equals(sessionKey()) || failSave) return failure("Fake save failed");
    saved = new LinkedHashMap<>(fields);
    String website = saved.get("businessWebsiteUrl").trim();
    if (!website.isEmpty() && !website.endsWith("/")) website += "/";
    saved.put("businessWebsiteUrl",website); version++;
    return CompletableFuture.completedFuture(new BusinessSettingsApi.Snapshot(version,saved));
  }
  private CompletableFuture<BusinessSettingsApi.Snapshot> failure(String message) {
    CompletableFuture<BusinessSettingsApi.Snapshot> result = new CompletableFuture<>();
    result.completeExceptionally(new IOException(message)); return result;
  }
}
