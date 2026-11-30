package dev.techlabs.staffplatform.printing.auth;

import dev.techlabs.staffplatform.identity.data.SessionManager;

/** Every printer operation requires the current backend-verified ADMIN session incarnation. */
public final class SessionPrinterAuthorization implements PrinterAuthorization {
  private final SessionManager sessions;
  public SessionPrinterAuthorization(SessionManager sessions) { this.sessions = sessions; }
  public String sessionKey(Operation operation) { return sessions.adminSessionKey(); }
  public AutoCloseable observe(Runnable changed) { return sessions.observe(changed); }
}
