package dev.techlabs.staffplatform.printing.discovery;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import dev.techlabs.staffplatform.printing.auth.*;
import java.util.concurrent.Executor;
import java.util.function.*;
import static dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.Operation.DISCOVER;

/** Owns discovery authorization, revocation, and suppression of obsolete asynchronous callbacks. */
public final class AuthorizedPrinterDiscovery implements PrinterDiscovery {
  private final PrinterAuthorization authorization;
  private final Function<BooleanSupplier, PrinterDiscovery> factory;
  private final Executor callbacks;
  private PrinterDiscovery delegate;
  private AutoCloseable subscription;
  private int generation;

  public static PrinterDiscovery android(Context context, String type, PrinterAuthorization authorization) {
    Handler main = new Handler(Looper.getMainLooper());
    return new AuthorizedPrinterDiscovery(authorization, allowed -> "LAN".equals(type)
        ? new NetworkPrinterDiscovery(context, allowed)
        : new BluetoothPrinterDiscovery(context, "BLE".equals(type), allowed), r -> main.post(r));
  }

  /** Dependency injection seam: test factories never create Android hardware transports. */
  public AuthorizedPrinterDiscovery(PrinterAuthorization authorization,
      Function<BooleanSupplier, PrinterDiscovery> factory, Executor callbacks) {
    this.authorization = authorization;
    this.factory = factory;
    this.callbacks = callbacks;
  }

  @Override public void start(Consumer<Device> found, Consumer<String> status) {
    stop();
    int token = generation;
    try {
      PrinterAccess.Lease owner = PrinterAccess.acquire(authorization, DISCOVER);
      delegate = factory.apply(owner::valid);
      subscription = owner.onRevoked(() -> callbacks.execute(() -> {
        if (token == generation) { stop(); status.accept(PrinterAccess.DENIED); }
      }));
      owner.check();
      delegate.start(device -> callbacks.execute(() -> {
        if (token == generation && owner.valid()) found.accept(device);
      }), message -> callbacks.execute(() -> {
        if (token == generation && owner.valid()) status.accept(message);
      }));
    } catch (RuntimeException denied) {
      stop();
      status.accept(denied.getMessage() == null ? "Printer discovery failed" : denied.getMessage());
    }
  }

  @Override public void stop() {
    generation++;
    try {
      if (delegate != null) delegate.stop();
    } finally {
      delegate = null;
      if (subscription != null) try { subscription.close(); } catch (Exception ignored) {}
      subscription = null;
    }
  }
}
