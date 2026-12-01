package dev.techlabs.staffplatform.printing.auth;

import java.util.*;
import static dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.Operation;

/** Captures one session at request time, then revalidates it at each side-effect boundary. */
public final class PrinterAccess {
  public static final String DENIED = "Printer operation denied: an authenticated ADMIN session is required.";
  private PrinterAccess() {}

  public static Lease acquire(PrinterAuthorization authorization, Operation... operations) {
    return new Lease(Objects.requireNonNull(authorization), operations);
  }

  public static final class Lease {
    private final PrinterAuthorization authorization;
    private final String session;
    private final Set<Operation> operations;
    private Lease(PrinterAuthorization authorization, Operation[] requested) {
      if (requested.length == 0) throw new IllegalArgumentException("An operation is required");
      this.authorization = authorization;
      operations = EnumSet.copyOf(Arrays.asList(requested));
      session = authorization.sessionKey(requested[0]);
      check();
    }
    public void check() {
      if (session == null || session.isEmpty()) throw new SecurityException(DENIED);
      for (Operation operation : operations)
        if (!session.equals(authorization.sessionKey(operation))) throw new SecurityException(DENIED);
    }
    /** Bind a request to the session that produced its source data. */
    public boolean belongsTo(String expected) { return expected != null && expected.equals(session); }
    public void require(Operation operation) {
      if (!operations.contains(operation)) throw new SecurityException(DENIED);
      check();
    }
    public boolean valid() {
      try { check(); return true; } catch (RuntimeException denied) { return false; }
    }
    public AutoCloseable onRevoked(Runnable revoked) {
      AutoCloseable subscription = authorization.observe(() -> { if (!valid()) revoked.run(); });
      if (!valid()) revoked.run(); // Covers revocation between acquisition and subscription.
      return subscription;
    }
  }
}
