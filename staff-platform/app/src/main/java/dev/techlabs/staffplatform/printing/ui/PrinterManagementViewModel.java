package dev.techlabs.staffplatform.printing.ui;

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
    authorizationSubscription = authorization.observe(() -> main.post(() -> {
      if (closed) return;
      draft = null;
      editing = false;
      authorizationChanged.setValue(true);
      message.setValue(available() ? "Printer authorization updated." : PrinterAccess.DENIED);
    }));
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

  public void diagnose(PrinterProfile p, boolean print) {
    PrinterAccess.Lease owner = print ? begin(CONFIGURE, DIAGNOSE, CONNECT, PRINT)
        : begin(CONFIGURE, DIAGNOSE, CONNECT);
    if (owner == null) return;
    final PrinterProfile snapshot;
    try { snapshot = p.copy(); }
    catch (RuntimeException invalid) { message.setValue("Invalid printer profile"); finish(); return; }
    if (!diagnostics.run(snapshot, print, owner::valid,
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
