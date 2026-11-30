package dev.techlabs.staffplatform.features.restaurantscheduling;

import android.app.Application;
import android.os.*;
import androidx.lifecycle.*;
import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Restaurant-local drafts survive configuration changes; session changes invalidate all work. */
public final class RestaurantSchedulingViewModel extends ViewModel {
  private final RestaurantSchedulingRepository repository;
  private final Executor ui;
  private final AutoCloseable subscription;
  private final MutableLiveData<RestaurantSchedulingState> state = new MutableLiveData<>();
  private RestaurantSchedulingApi.Snapshot schedule;
  private String key, timezone = "", message = "", editor;
  private final Map<String,String> draft = new LinkedHashMap<>();
  private final Set<Integer> expanded = new HashSet<>(Arrays.asList(0,1,2));
  private boolean busy, closed, reloadRequired;
  private long generation;
  public static ViewModelProvider.Factory factory(Application application) {
    return new ViewModelProvider.Factory() {
      @Override public <T extends ViewModel> T create(Class<T> type) {
        Handler main = new Handler(Looper.getMainLooper());
        return type.cast(new RestaurantSchedulingViewModel(
            ((StaffPlatformApplication)application).restaurantScheduling(), main::post));
      }
    };
  }
  public RestaurantSchedulingViewModel(RestaurantSchedulingRepository repository, Executor ui) {
    this.repository = repository; this.ui = ui; key = repository.sessionKey();
    subscription = repository.observeSession(() -> ui.execute(this::sessionChanged));
    publish(); load();
  }
  public LiveData<RestaurantSchedulingState> state() { return state; }
  public RestaurantSchedulingState current() { return state.getValue(); }
  private boolean allowed() { return key != null && key.equals(repository.sessionKey()); }
  private boolean editable() { return !closed && allowed() && !busy && schedule != null && !reloadRequired; }
  private void publish() { state.setValue(new RestaurantSchedulingState(schedule, allowed(), busy,
      reloadRequired, timezone, message, draft, editor, expanded)); }
  private void sessionChanged() {
    if (closed || allowed()) return;
    generation++; key = null; schedule = null; draft.clear(); editor = null; timezone = "";
    busy = false; message = "Session changed. Sign in again."; publish();
  }
  public void toggleSection(int section) {
    if (!expanded.remove(section)) expanded.add(section); publish();
  }
  public void timezone(String value) { if (editable()) { timezone = value; message = ""; publish(); } }
  public void editWindow(RestaurantSchedulingApi.Window window) {
    if (!editable()) return;
    editor = "window"; draft.clear();
    if (window != null) { draft.put("id", window.id); draft.put("version", Long.toString(window.version)); }
    draft.put("day", window == null ? "1" : Integer.toString(window.dayOfWeek));
    draft.put("opens", window == null ? "" : window.opensAt.toString());
    draft.put("closes", window == null ? "" : window.closesAt.toString());
    draft.put("active", window == null ? "true" : Boolean.toString(window.active));
    draft.put("order", window == null ? "0" : Integer.toString(window.displayOrder)); message = ""; publish();
  }
  public void editClosure(RestaurantSchedulingApi.Closure closure) {
    if (!editable()) return;
    editor = "closure"; draft.clear();
    if (closure != null) { draft.put("id", closure.id); draft.put("version", Long.toString(closure.version)); }
    draft.put("date", closure == null ? "" : closure.closedDate.toString());
    draft.put("reason", closure == null ? "" : closure.reason); message = ""; publish();
  }
  public void change(String field, String value) {
    if (editable() && editor != null && draft.containsKey(field) && !field.equals("id") && !field.equals("version")) {
      draft.put(field, value); message = ""; publish();
    }
  }
  public void cancelEditor() { if (!busy) { editor = null; draft.clear(); message = ""; publish(); } }
  public void discard() {
    if (busy) return;
    editor = null; draft.clear(); if (schedule != null) timezone = schedule.timezone; message = ""; publish();
  }
  public void load() {
    if (closed || busy || !allowed()) return;
    busy = true; message = ""; long ticket = ++generation; publish();
    repository.load(key).whenComplete((data, error) -> ui.execute(() -> complete(ticket, data, error, false)));
  }
  public void saveTimezone() {
    if (!editable() || timezone.equals(schedule.timezone)) return;
    try { mutate("PUT", "/settings", RestaurantSchedulingApi.timezoneBody(timezone, schedule.version)); }
    catch (IllegalArgumentException e) { message = e.getMessage(); publish(); }
  }
  public void saveEditor() {
    if (!editable() || editor == null) return;
    try {
      String id = draft.get("id"); long version = Long.parseLong(draft.getOrDefault("version", "0"));
      if ("window".equals(editor)) {
        RestaurantSchedulingApi.Window w = new RestaurantSchedulingApi.Window(id, Integer.parseInt(draft.get("day")),
            LocalTime.parse(draft.get("opens")), LocalTime.parse(draft.get("closes")),
            Boolean.parseBoolean(draft.get("active")), Integer.parseInt(draft.get("order")), version);
        mutate(id == null ? "POST" : "PUT", "/hours" + (id == null ? "" : "/" + RestaurantSchedulingApi.uuid(id)),
            RestaurantSchedulingApi.windowBody(w));
      } else {
        RestaurantSchedulingApi.Closure c = new RestaurantSchedulingApi.Closure(id, LocalDate.parse(draft.get("date")),
            draft.get("reason"), version);
        mutate(id == null ? "POST" : "PUT", "/closed-dates" + (id == null ? "" : "/" + RestaurantSchedulingApi.uuid(id)),
            RestaurantSchedulingApi.closureBody(c));
      }
    } catch (RuntimeException e) {
      message = "Check the date, weekday, whole-second times and display order. Opening and closing must differ; reason is limited to 500 characters.";
      publish();
    }
  }
  public void remove(boolean window, String id, long version) {
    if (editable()) mutate("DELETE", (window ? "/hours/" : "/closed-dates/") +
        RestaurantSchedulingApi.uuid(id) + "?version=" + version, null);
  }
  private void mutate(String method, String suffix, JsonObject body) {
    busy = true; message = ""; long ticket = ++generation; publish();
    repository.mutate(key, method, suffix, body)
        .whenComplete((data, error) -> ui.execute(() -> complete(ticket, data, error, true)));
  }
  private void complete(long ticket, RestaurantSchedulingApi.Snapshot data, Throwable error, boolean mutation) {
    if (closed || ticket != generation) return;
    if (!allowed()) { sessionChanged(); return; }
    busy = false;
    if (error == null && data != null) {
      schedule = data; timezone = data.timezone; editor = null; draft.clear(); reloadRequired = false;
      message = mutation ? "Restaurant schedule saved." : "";
    } else {
      while (error instanceof CompletionException && error.getCause() != null) error = error.getCause();
      int status = error instanceof ApiFailure ? ((ApiFailure)error).status : 0;
      if (status == 401 || status == 403) { key = null; sessionChanged(); return; }
      // Never replay an uncertain creation or overwrite a concurrent edit.
      reloadRequired = mutation && (status == 0 || status == 409 || status >= 500);
      message = status == 409 ? "Schedule changed or date already closed. Reload and review before saving again."
          : status == 400 ? "The server rejected these values. Check the fields and try again."
          : "Restaurant scheduling request failed.";
      if (reloadRequired) message += " The change may have completed. Reload authoritative data before another change. Your draft is retained.";
    }
    publish();
  }
  @Override protected void onCleared() {
    closed = true; generation++;
    try { subscription.close(); } catch (Exception ignored) { }
  }
}
