package dev.techlabs.staffplatform.printing.connection;

import dev.techlabs.staffplatform.printing.auth.*;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import static dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.Operation.*;

/** Service boundary around either Android transports or explicitly injected test fakes. */
public final class AuthorizedPrinterConnections implements PrinterConnectionManager {
  interface Transport {
    PrinterConnection open(PrinterProfile profile, java.util.function.BooleanSupplier allowed) throws IOException;
  }
  private final Transport transport;
  private final PrinterAuthorization authorization;
  public AuthorizedPrinterConnections(PrinterConnectionManager transport, PrinterAuthorization authorization) {
    this((profile, allowed) -> transport.open(profile), authorization);
  }
  AuthorizedPrinterConnections(Transport transport, PrinterAuthorization authorization) {
    this.transport = transport;
    this.authorization = authorization;
  }
  @Override public PrinterConnection open(PrinterProfile profile) throws IOException {
    PrinterAccess.Lease owner = PrinterAccess.acquire(authorization, CONNECT);
    owner.check();
    PrinterConnection raw = transport.open(profile, owner::valid);
    class Guarded implements PrinterConnection {
      private final AtomicBoolean closed = new AtomicBoolean();
      private volatile AutoCloseable subscription;
      public void send(byte[] bytes) throws IOException {
        owner.check();
        PrinterAccess.Lease printing = PrinterAccess.acquire(authorization, PRINT);
        if (closed.get()) throw new IOException("Printer connection closed");
        printing.check();
        owner.check();
        raw.send(bytes);
      }
      public void close() throws IOException {
        if (closed.compareAndSet(false, true)) {
          try { raw.close(); } finally {
            if (subscription != null) try { subscription.close(); } catch (Exception ignored) {}
          }
        }
      }
      void revoked() { try { close(); } catch (IOException ignored) {} }
    }
    Guarded guarded = new Guarded();
    try {
      guarded.subscription = owner.onRevoked(guarded::revoked);
      if (guarded.closed.get()) guarded.subscription.close();
      owner.check();
      return guarded;
    } catch (Exception denied) {
      try { guarded.close(); } catch (IOException ignored) {}
      if (denied instanceof RuntimeException) throw (RuntimeException) denied;
      throw new IOException("Printer authorization subscription failed", denied);
    }
  }
}
