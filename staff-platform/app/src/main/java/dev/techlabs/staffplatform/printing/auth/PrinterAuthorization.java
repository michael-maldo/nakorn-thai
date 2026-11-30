package dev.techlabs.staffplatform.printing.auth;

/**
 * Thread-safe adapter to the future session provider. Return a nonempty opaque session incarnation
 * only for an authenticated, valid ADMIN session permitted to perform the operation; otherwise null.
 * Change the incarnation on logout, expiry, role/permission change, and every new login (even the
 * same user). Publish state before notifying listeners. No navigation or Android permission is a grant.
 */
public interface PrinterAuthorization {
  enum Operation { CONFIGURE, DISCOVER, CONNECT, DIAGNOSE, PRINT }

  String sessionKey(Operation operation);

  /** Notify on every authorization change. Callbacks must be quick and may run on any thread. */
  AutoCloseable observe(Runnable changed);

  PrinterAuthorization DENY_ALL = new PrinterAuthorization() {
    public String sessionKey(Operation operation) { return null; }
    public AutoCloseable observe(Runnable changed) { return () -> {}; }
  };
}
