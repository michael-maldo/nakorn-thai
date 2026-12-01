package dev.techlabs.staffplatform.printing.ui;

import dev.techlabs.staffplatform.printing.formatting.TypographyComparisonDocketFormatter.ColumnMode;

import android.app.Application;
import androidx.lifecycle.*;
import dev.techlabs.staffplatform.printing.connection.*;
import dev.techlabs.staffplatform.printing.data.*;
import dev.techlabs.staffplatform.printing.diagnostics.*;
import dev.techlabs.staffplatform.printing.model.*;
import java.util.*;
import java.util.concurrent.*;
import dev.techlabs.staffplatform.printing.auth.*;
import dev.techlabs.staffplatform.printing.discovery.*;
import static dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.Operation.*;

public final class PrinterManagementViewModel extends AndroidViewModel {
  private final ExecutorService executor = Executors.newSingleThreadExecutor();
  private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
  private final PrinterConfigurationRepository repository;
  private final PrinterDiagnostics diagnostics;
  public final MutableLiveData<List<PrinterProfile>> profiles =
      new MutableLiveData<>(Collections.emptyList());
  public final MutableLiveData<String> message = new MutableLiveData<>("Loading printer profiles…");
  public final MutableLiveData<Boolean> busy = new MutableLiveData<>(true);
  private List<PrinterProfile> current = new ArrayList<>();
  private boolean working = true;
  public PrinterProfile draft;
  public boolean editing;
  public String draftPortText;
  private String editorSession;

  public void beginEditing(PrinterProfile profile) {
    String key = authorization.sessionKey(CONFIGURE);
    if (key == null || key.isEmpty()) return;
    draft = profile.copy();
    draftPortText = null;
    editorSession = key;
    editing = true;
  }

  public void cancelEditing() {
    editing = false;
    draft = null;
    draftPortText = null;
    editorSession = null;
  }

  private volatile boolean closed;
  private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
  private final PrinterAuthorization authorization;
  private final java.util.List<Runnable> closing = new CopyOnWriteArrayList<>();
  private AutoCloseable authorizationSubscription;
  public final MutableLiveData<Boolean> authorizationChanged = new MutableLiveData<>(false);

  public PrinterManagementViewModel(Application a) {
    this(a, new SessionPrinterAuthorization(
        ((dev.techlabs.staffplatform.StaffPlatformApplication) a).sessions()));
  }

  private PrinterManagementViewModel(Application a, PrinterAuthorization authorization) {
    this(a, new PrinterConfigurationRepository(a, authorization), null, authorization);
  }

  /** Injectable storage/transport for tests; null selects the Android transport. */
  PrinterManagementViewModel(Application a, PrinterConfigurationRepository repository,
      PrinterConnectionManager connections, PrinterAuthorization provider) {
    super(a);
    this.repository = repository;
    this.authorization = new PrinterAuthorization() {
      public String sessionKey(Operation operation) {
        return closed ? null : provider.sessionKey(operation);
      }
      public AutoCloseable observe(Runnable changed) {
        closing.add(changed);
        AutoCloseable parent = provider.observe(changed);
        return () -> { closing.remove(changed); parent.close(); };
      }
    };
    authorizationSubscription = authorization.observe(() -> {
      // Capture the notification's key before dispatch: a rapid revoke/relogin must not
      // be mistaken for a harmless update when the main thread later processes it.
      final String notifiedKey = authorization.sessionKey(CONFIGURE);
      main.post(() -> {
        if (closed) return;
        String currentKey = authorization.sessionKey(CONFIGURE);
        if (editing && (!Objects.equals(editorSession, notifiedKey)
            || !Objects.equals(editorSession, currentKey))) cancelEditing();
        authorizationChanged.setValue(true);
        if (currentKey == null) message.setValue(PrinterAccess.DENIED);
      });
    });
    diagnostics = new PrinterDiagnostics(
        connections == null ? new AndroidPrinterConnections(a, timer, authorization) : connections,
        executor, timer, 8000, authorization);
    executor.execute(
        () -> {
          current = repository.load();
          profiles.postValue(new ArrayList<>(current));
          message.postValue(
              repository.warning.isEmpty()
                  ? (available() ? "Profiles are device-local. Saved does not mean online."
                      : "Printer management requires a verified ADMIN session.")
                  : repository.warning);
          synchronized (this) {
            working = false;
          }
          busy.postValue(false);
        });
  }

  public boolean available() {
    return available(CONFIGURE);
  }

  public boolean available(PrinterAuthorization.Operation operation) {
    try { PrinterAccess.acquire(authorization, operation); return true; }
    catch (RuntimeException denied) { return false; }
  }

  public PrinterDiscovery discovery(String type) {
    return AuthorizedPrinterDiscovery.android(getApplication(), type, authorization);
  }

  private synchronized PrinterAccess.Lease begin(PrinterAuthorization.Operation... operations) {
    final PrinterAccess.Lease owner;
    try { owner = PrinterAccess.acquire(authorization, operations); }
    catch (RuntimeException denied) { message.setValue(PrinterAccess.DENIED); return null; }
    if (working || diagnostics.busy()) return null;
    working = true;
    busy.setValue(true);
    return owner;
  }

  public void save(PrinterProfile p, boolean remove) {
    PrinterAccess.Lease owner = begin(CONFIGURE);
    if (owner == null) return;
    // Detach mutable editor data before handing the request to the worker.
    final PrinterProfile snapshot;
    try { snapshot = p.copy(); }
    catch (RuntimeException invalid) { message.setValue("Invalid printer profile"); finish(); return; }
    final boolean editorSave = !remove && editing && draft != null && draft.id.equals(snapshot.id);
    final String saveSession = editorSession;
    if (editorSave && !owner.belongsTo(saveSession)) {
      cancelEditing();
      authorizationChanged.setValue(true);
      message.setValue(PrinterAccess.DENIED);
      finish();
      return;
    }
    try {
      executor.execute(() -> {
        try {
          owner.require(CONFIGURE);
          List<PrinterProfile> next = new ArrayList<>(current);
          next.removeIf(x -> x.id.equals(snapshot.id));
          if (!remove) { snapshot.validate(); next.add(snapshot); }
          repository.save(next, owner);
          current = next;
          profiles.postValue(new ArrayList<>(current));
          message.postValue(remove ? "Printer removed" : "Printer profile saved; physical output remains unverified");
          if (editorSave) main.post(() -> {
            if (!closed && owner.valid() && editing && draft != null
                && snapshot.id.equals(draft.id) && Objects.equals(saveSession, editorSession)) {
              cancelEditing();
              authorizationChanged.setValue(true);
            }
          });
        } catch (Exception failure) {
          message.postValue(failure.getMessage());
        } finally { finish(); }
      });
    } catch (RejectedExecutionException stopped) { finish(); }
  }

  private synchronized void finish() {
    working = false;
    busy.postValue(false);
  }

  public String diagnosticSession() { return authorization.sessionKey(CONFIGURE); }

  public void diagnose(PrinterProfile p, boolean print) {
    diagnose(p, print, false, false, null);
  }

  public void diagnose(PrinterProfile p, boolean print, boolean calibration, boolean modelConfirmed,
      String expectedSession) {
    diagnose(p, print, calibration, modelConfirmed, expectedSession, null);
  }

  public void diagnose(PrinterProfile p, boolean print, boolean calibration, boolean modelConfirmed,
      String expectedSession, ColumnMode comparison) {
    if ((calibration || comparison != null) && (!print || !modelConfirmed)) {
      message.setValue("Confirm the selected printer is an Epson TM-m30II."); return;
    }
    if (expectedSession != null && !expectedSession.equals(diagnosticSession())) {
      message.setValue(PrinterAccess.DENIED); return;
    }
    PrinterAccess.Lease owner = print ? begin(CONFIGURE, DIAGNOSE, CONNECT, PRINT)
        : begin(CONFIGURE, DIAGNOSE, CONNECT);
    if (owner == null) return;
    if (expectedSession != null && !expectedSession.equals(diagnosticSession())) {
      message.setValue(PrinterAccess.DENIED); finish(); return;
    }
    final PrinterProfile snapshot;
    try { snapshot = p.copy(); }
    catch (RuntimeException invalid) { message.setValue("Invalid printer profile"); finish(); return; }
    if (!diagnostics.run(snapshot, print, calibration, modelConfirmed, comparison, owner::valid,
        s -> record(snapshot, s, owner),
        s -> {
          try {
            if (owner.valid()) record(snapshot, s, owner);
            else message.postValue(s);
          } catch (Exception failure) {
            message.postValue(s + " · Could not persist diagnostic result");
          } finally { finish(); }
        })) finish();
  }

  private void record(PrinterProfile p, String result, PrinterAccess.Lease owner) {
    owner.require(CONFIGURE);
    List<PrinterProfile> next = new ArrayList<>();
    for (PrinterProfile x : current) {
      PrinterProfile copy = x.copy();
      if (x.id.equals(p.id)) {
        copy.lastDiagnostic = result;
        copy.diagnosticAt = System.currentTimeMillis();
      }
      next.add(copy);
    }
    repository.save(next, owner);
    current = next;
    profiles.postValue(new ArrayList<>(current));
    message.postValue(result);
  }

  @Override
  protected void onCleared() {
    closed = true;
    for (Runnable changed : closing) changed.run();
    closing.clear();
    main.removeCallbacksAndMessages(null);
    if (authorizationSubscription != null) try { authorizationSubscription.close(); } catch (Exception ignored) {}
    // Keep deadlines alive until any bounded in-flight operation finishes.
    executor.execute(timer::shutdown);
    executor.shutdown();
  }
}
