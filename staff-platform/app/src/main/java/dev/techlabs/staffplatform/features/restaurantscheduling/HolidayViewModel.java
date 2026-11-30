package dev.techlabs.staffplatform.features.restaurantscheduling;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.*;
import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.util.*;
import java.util.concurrent.*;

/** Retains the form across configuration changes; transport and session checks remain off the UI thread. */
public final class HolidayViewModel extends ViewModel {
  public static final class State {
    public final List<HolidayRepository.Holiday> holidays;
    public final Map<String,String> draft;
    public final boolean authorized, busy, expanded, editing, dirty, valid, reloadRequired;
    public final String message;
    State(List<HolidayRepository.Holiday> holidays, Map<String,String> draft, boolean authorized,
        boolean busy, boolean expanded, boolean editing, boolean dirty, boolean valid,
        boolean reloadRequired, String message) {
      this.holidays = holidays == null ? null : Collections.unmodifiableList(new ArrayList<>(holidays));
      this.draft = Collections.unmodifiableMap(new LinkedHashMap<>(draft));
      this.authorized = authorized; this.busy = busy; this.expanded = expanded;
      this.editing = editing; this.dirty = dirty; this.valid = valid;
      this.reloadRequired = reloadRequired; this.message = message;
    }
  }
  private final HolidayRepository repository;
  private final Executor ui;
  private final AutoCloseable subscription;
  private final MutableLiveData<State> state = new MutableLiveData<>();
  private final Map<String,String> draft = new LinkedHashMap<>(), original = new LinkedHashMap<>();
  private List<HolidayRepository.Holiday> holidays;
  private String key, message = "";
  private boolean busy, expanded = true, editing, reloadRequired, closed;
  private long generation;
  public static ViewModelProvider.Factory factory(Application application) {
    return new ViewModelProvider.Factory() {
      @Override public <T extends ViewModel> T create(Class<T> type) {
        Handler main = new Handler(Looper.getMainLooper());
        return type.cast(new HolidayViewModel(((StaffPlatformApplication)application).holidays(), main::post));
      }
    };
  }
  public HolidayViewModel(HolidayRepository repository, Executor ui) {
    this.repository = repository; this.ui = ui; key = repository.sessionKey();
    subscription = repository.observeSession(() -> ui.execute(this::sessionChanged));
    publish(); load();
  }
  public LiveData<State> state() { return state; }
  public State current() { return state.getValue(); }
  private boolean allowed() { return key != null && key.equals(repository.sessionKey()); }
  private boolean editable() { return !closed && allowed() && !busy && !reloadRequired && holidays != null; }
  private boolean valid() {
    if (!editing) return false;
    try { request(); return true; } catch (RuntimeException ignored) { return false; }
  }
  private boolean dirty() { return editing && !draft.equals(original); }
  private void publish() {
    state.setValue(new State(holidays, draft, allowed(), busy, expanded, editing, dirty(), valid(), reloadRequired, message));
  }
  private void sessionChanged() {
    if (closed || allowed()) return;
    generation++; key = null; holidays = null; draft.clear(); original.clear(); editing = false;
    busy = false; reloadRequired = false; message = "Session changed. Sign in again."; publish();
  }
  public void toggle() { expanded = !expanded; publish(); }
  public void edit(HolidayRepository.Holiday holiday) {
    if (!editable() || editing) return;
    draft.clear();
    if (holiday != null) {
      draft.put("id", holiday.id); draft.put("version", Long.toString(holiday.version));
    }
    draft.put("name", holiday == null ? "" : holiday.name);
    draft.put("start", holiday == null ? "" : holiday.start.toString());
    draft.put("end", holiday == null ? "" : holiday.end.toString());
    draft.put("recurrence", holiday == null ? "ONE_TIME" : holiday.recurrence);
    draft.put("surcharge", holiday == null ? "0.00" : holiday.surchargePercentage.toPlainString());
    draft.put("notes", holiday == null ? "" : holiday.notes);
    draft.put("active", holiday == null ? "true" : Boolean.toString(holiday.active));
    original.clear(); original.putAll(draft); editing = true; message = ""; publish();
  }
  public void change(String field, String value) {
    if (!editable() || !editing || !draft.containsKey(field) || field.equals("id") || field.equals("version")) return;
    if (field.equals("start") && (draft.get("end").isEmpty() || draft.get("end").equals(draft.get("start"))))
      draft.put("end", value);
    draft.put(field, value); message = ""; publish();
  }
  public void discard() {
    if (busy) return;
    editing = false; draft.clear(); original.clear(); message = ""; publish();
  }
  private JsonObject request() {
    return HolidayRepository.body(draft.get("name"), draft.get("start"), draft.get("end"),
        draft.get("recurrence"), draft.get("notes"), Boolean.parseBoolean(draft.get("active")),
        draft.containsKey("version") ? Long.valueOf(draft.get("version")) : null, draft.get("surcharge"));
  }
  public void load() {
    if (closed || busy || !allowed()) return;
    busy = true; message = ""; long ticket = ++generation; publish();
    repository.load(key).whenComplete((result, error) -> ui.execute(() -> complete(ticket, result, error, false)));
  }
  public void save() {
    if (!editable() || !editing || !dirty()) return;
    try {
      JsonObject body = request(); String id = draft.get("id");
      mutate(id == null ? "POST" : "PUT", id, null, body);
    } catch (RuntimeException invalid) { message = invalid.getMessage(); publish(); }
  }
  public void remove(String id, long version) {
    if (editable() && !editing) mutate("DELETE", id, version, null);
  }
  private void mutate(String method, String id, Long version, JsonObject body) {
    busy = true; message = ""; long ticket = ++generation; publish();
    repository.mutate(key, method, id, version, body)
        .whenComplete((result, error) -> ui.execute(() -> complete(ticket, result, error, true)));
  }
  private void complete(long ticket, List<HolidayRepository.Holiday> result, Throwable error, boolean mutation) {
    if (closed || ticket != generation) return;
    if (!allowed()) { sessionChanged(); return; }
    busy = false;
    if (error == null && result != null) {
      holidays = result; reloadRequired = false;
      if (mutation) { editing = false; draft.clear(); original.clear(); }
      message = mutation ? "Holiday definitions updated." : "";
    } else {
      while (error instanceof CompletionException && error.getCause() != null) error = error.getCause();
      int status = error instanceof ApiFailure ? ((ApiFailure) error).status : 0;
      if (status == 401 || status == 403) { key = null; sessionChanged(); return; }
      reloadRequired = mutation && (status == 0 || status == 409 || status >= 500);
      message = status == 409 ? "Holiday changed or a duplicate exists. Reload and review the list."
          : status == 400 ? "The server rejected these holiday values. Check the form."
          : "Could not load or save holiday definitions.";
      if (reloadRequired) message += " The outcome may be uncertain; reload before another change. Your draft is retained.";
    }
    publish();
  }
  @Override protected void onCleared() {
    closed = true; generation++;
    try { subscription.close(); } catch (Exception ignored) { }
  }
}
