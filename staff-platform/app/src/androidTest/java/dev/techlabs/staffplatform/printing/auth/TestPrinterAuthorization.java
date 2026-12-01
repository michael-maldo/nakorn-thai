package dev.techlabs.staffplatform.printing.auth;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test-only session source. This class is never packaged in the application APK. */
public final class TestPrinterAuthorization implements PrinterAuthorization {
  private volatile String key;
  private int incarnation;
  private final Set<Operation> allowed = EnumSet.allOf(Operation.class);
  private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
  public TestPrinterAuthorization(boolean authorized) { if (authorized) key = "test-session-0"; }
  public synchronized String sessionKey(Operation operation) { return allowed.contains(operation) ? key : null; }
  public AutoCloseable observe(Runnable changed) { listeners.add(changed); return () -> listeners.remove(changed); }
  public void notifyUnchanged() { changed(); }
  public void revoke() { key = null; changed(); }
  public void newSession() { key = "test-session-" + ++incarnation; changed(); }
  public void deny(Operation operation) {
    synchronized (this) { allowed.remove(operation); }
    // Permission changes invalidate every outstanding lease.
    key = "test-session-" + ++incarnation;
    changed();
  }
  private void changed() { for (Runnable listener : listeners) listener.run(); }
  public int subscriptions() { return listeners.size(); }
}
