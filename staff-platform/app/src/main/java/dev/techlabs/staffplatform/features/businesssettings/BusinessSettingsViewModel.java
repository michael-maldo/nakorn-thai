package dev.techlabs.staffplatform.features.businesssettings;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.*;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Executor;

/** Draft and section state survive rotation; neither is persisted across authenticated sessions. */
public final class BusinessSettingsViewModel extends ViewModel {
  private final BusinessSettingsRepository repository;
  private final Executor ui;
  private final MutableLiveData<BusinessSettingsState> state = new MutableLiveData<>();
  private final AutoCloseable subscription;
  private BusinessSettingsApi.Snapshot baseline;
  private Map<String, String> draft = new LinkedHashMap<>();
  private final Set<Integer> expanded = new HashSet<>(Arrays.asList(0,1,2,3,4,5,6));
  private String key, message = "";
  private boolean loading, saving, closed;
  private long generation;

  public static ViewModelProvider.Factory factory(Application application) {
    return new ViewModelProvider.Factory() {
      @Override public <T extends ViewModel> T create(Class<T> type) {
        Handler main = new Handler(Looper.getMainLooper());
        return type.cast(new BusinessSettingsViewModel(
            ((StaffPlatformApplication) application).businessSettings(), main::post));
      }
    };
  }
  public BusinessSettingsViewModel(BusinessSettingsRepository repository, Executor ui) {
    this.repository = repository; this.ui = ui; key = repository.sessionKey();
    subscription = repository.observeSession(() -> ui.execute(this::sessionChanged));
    publish();
    load();
  }
  public LiveData<BusinessSettingsState> state() { return state; }
  public BusinessSettingsState current() { return state.getValue(); }
  private boolean allowed() { return key != null && key.equals(repository.sessionKey()); }
  private void sessionChanged() {
    if (closed || allowed()) return;
    generation++; key = null; baseline = null; draft.clear(); loading = saving = false;
    message = "Session changed. Sign in again to load business settings."; publish();
  }
  private void publish() {
    state.setValue(new BusinessSettingsState(loading, saving, allowed(),
        baseline != null && !draft.equals(baseline.fields), draft, validate(draft), expanded, message));
  }
  public void change(String field, String value) {
    if (!allowed() || loading || saving || baseline == null || !BusinessSettingsApi.KEYS.contains(field)) return;
    draft.put(field, value); message = ""; publish();
  }
  public void toggleSection(int section) {
    if (section < 0 || section >= 7) return;
    if (!expanded.remove(section)) expanded.add(section);
    publish();
  }
  public void cancel() {
    if (loading || saving || baseline == null || !allowed()) return;
    draft = new LinkedHashMap<>(baseline.fields); message = "Changes discarded."; publish();
  }
  public void load() {
    if (closed || loading || saving || !allowed()) { publish(); return; }
    final long ticket = ++generation;
    loading = true; message = ""; publish();
    repository.load(key).whenComplete((data, failure) -> ui.execute(() -> complete(ticket, data, failure, false)));
  }
  public void save() {
    if (closed || !current().canSave) return;
    final long ticket = ++generation;
    saving = true; message = ""; publish();
    repository.save(key, baseline, new LinkedHashMap<>(draft))
        .whenComplete((data, failure) -> ui.execute(() -> complete(ticket, data, failure, true)));
  }
  private void complete(long ticket, BusinessSettingsApi.Snapshot data, Throwable failure, boolean saved) {
    if (closed || ticket != generation) return;
    if (!allowed()) { sessionChanged(); return; }
    loading = saving = false;
    if (failure == null && data != null) {
      baseline = data; draft = new LinkedHashMap<>(data.fields);
      message = saved ? "Business settings saved." : "";
    } else {
      Throwable cause = failure;
      while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();
      message = cause instanceof ApiFailure && ((ApiFailure) cause).status == 409
          ? "Configuration changed on the server. Your edits are retained. Reload and review before saving again."
          : (cause == null ? "Incomplete settings response." : cause.getMessage());
      if (saved) message += " Your edits are retained. A network failure may mean the save completed; reload to confirm before retrying.";
    }
    publish();
  }
  public boolean needsSaveConfirmation() {
    if (baseline == null) return false;
    for (String field : Arrays.asList("payAtRestaurantEnabled", "orderPhoneRequired", "reservationPhoneRequired"))
      if ("true".equals(baseline.fields.get(field)) && "false".equals(draft.get(field))) return true;
    return false;
  }
  public static Map<String, String> validate(Map<String, String> fields) {
    Map<String, String> errors = new LinkedHashMap<>();
    for (Map.Entry<String, String> entry : fields.entrySet()) {
      String value = entry.getValue(), field = entry.getKey();
      if (value == null || value.length() > 500 || value.chars().anyMatch(c -> c < 32)) {
        errors.put(field, "Use at most 500 characters without control characters."); continue;
      }
      if (!BusinessSettingsApi.text(field) && !value.equals("true") && !value.equals("false"))
        errors.put(field, "Choose enabled or disabled.");
      if (field.endsWith("EmailAddress") && !value.trim().isEmpty()
          && (value.trim().length() > 254 || !value.trim().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")))
        errors.put(field, "Enter a usable email address (maximum 254 characters).");
    }
    for (String prefix : Arrays.asList("staffOrder", "staffReservation"))
      if ("true".equals(fields.get(prefix + "Email"))
          && fields.getOrDefault(prefix + "EmailAddress", "").trim().isEmpty())
        errors.put(prefix + "EmailAddress", "An email address is required for staff notifications.");
    String website = fields.getOrDefault("businessWebsiteUrl", "").trim();
    if (!website.isEmpty()) {
      try {
        URI u = URI.create(website);
        boolean loopback = Arrays.asList("localhost", "127.0.0.1", "[::1]").contains(u.getHost());
        if (u.getHost() == null || u.getUserInfo() != null || u.getRawQuery() != null || u.getRawFragment() != null
            || u.getPort() == 0 || u.getPort() > 65535 || !u.normalize().equals(u)
            || u.getRawPath().contains("%") || u.getRawPath().contains("//")
            || !("https".equalsIgnoreCase(u.getScheme()) || loopback && "http".equalsIgnoreCase(u.getScheme())))
          throw new IllegalArgumentException();
      } catch (RuntimeException invalid) { errors.put("businessWebsiteUrl", "Use an HTTPS website without credentials, query or fragment. HTTP loopback requires backend development mode."); }
    }
    for (String flow : Arrays.asList("order", "reservation"))
      if ("true".equals(fields.get(flow + "Sms")) && !"true".equals(fields.get(flow + "PhoneRequired")))
        errors.put(flow + "Sms", "SMS updates require verified mobile contacts.");
    if ("true".equals(fields.get("orderingEnabled"))
        && Arrays.asList("paypalEnabled", "payidEnabled", "payAtRestaurantEnabled").stream()
            .noneMatch(field -> "true".equals(fields.get(field))))
      errors.put("orderingEnabled", "Keep at least one payment method enabled for online ordering.");
    return errors;
  }
  @Override protected void onCleared() {
    closed = true; generation++;
    try { subscription.close(); } catch (Exception ignored) { }
  }
}
