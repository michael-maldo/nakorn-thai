package dev.techlabs.staffplatform.identity.data;

import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/**
 * One serialized auth transport, atomic in-memory grants, and explicit uncertain-network states.
 * No credential is exposed through observable State. Never call backend methods on the UI thread.
 */
public final class SessionManager implements AutoCloseable {
  public enum Status { RESTORING, LOGIN_REQUIRED, AUTHENTICATED, UNVERIFIED, LOGGING_OUT, LOGOUT_PENDING }
  public static final class State {
    public final Status status;
    public final boolean busy;
    public final String message, username, incarnation;
    State(Status status, boolean busy, String message, String username, String incarnation) {
      this.status = status; this.busy = busy; this.message = message;
      this.username = username; this.incarnation = incarnation;
    }
  }
  private static final class Grant {
    final String key, id, username;
    final Long version;
    final long deadline, monotonicDeadline;
    Grant(String key, Session session, long deadline, long lifetimeMillis) {
      this.key = key; this.id = session.user.id; this.username = session.user.username;
      this.version = session.user.version; this.deadline = deadline;
      this.monotonicDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(lifetimeMillis);
    }
  }
  private final Object lock = new Object();
  private final Supplier<AuthBackend> factory;
  private final SessionFlags flags;
  private final ExecutorService worker;
  private final ScheduledExecutorService timer;
  private final Clock clock;
  private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
  private volatile State state = new State(Status.RESTORING, true, "Restoring session…", null, null);
  private volatile Grant grant;
  private AuthBackend backend;
  private Session session; // Worker-owned credential; never returned to the UI.
  private long epoch;
  private boolean started, closed;
  private volatile boolean foreground;
  private ScheduledFuture<?> expiry, heartbeat;

  public SessionManager(Supplier<AuthBackend> factory, SessionFlags flags) {
    this(factory, flags, Executors.newSingleThreadExecutor(), Executors.newSingleThreadScheduledExecutor(), Clock.systemUTC());
  }
  public SessionManager(Supplier<AuthBackend> factory, SessionFlags flags, ExecutorService worker,
      ScheduledExecutorService timer, Clock clock) {
    this.factory = factory; this.flags = flags; this.worker = worker; this.timer = timer; this.clock = clock;
  }
  public State state() { return state; }
  public AutoCloseable observe(Runnable changed) {
    listeners.add(changed);
    return () -> listeners.remove(changed);
  }
  private void changed() { for (Runnable listener : listeners) listener.run(); }
  private AuthBackend backend() { if (backend == null) backend = factory.get(); return backend; }

  public void start() {
    final long request;
    synchronized (lock) {
      if (started || closed) return;
      started = true;
      request = epoch;
      heartbeat = timer.scheduleWithFixedDelay(() -> {
        if (foreground) revalidate();
      }, 30, 30, TimeUnit.SECONDS);
    }
    submitValidation(request, false, null, null);
  }
  public void foreground(boolean active) {
    synchronized (lock) { foreground = active; }
    if (active && started) revalidate();
  }
  public void login(String username, String password) {
    if (username == null || username.trim().isEmpty() || username.trim().length() > 50
        || password == null || password.trim().isEmpty() || password.getBytes(StandardCharsets.UTF_8).length > 72) {
      synchronized (lock) {
        if (state.busy || grant != null) return;
        state = new State(Status.LOGIN_REQUIRED, false, "Enter a username and password (maximum 72 password bytes).", null, null);
      }
      changed(); return;
    }
    final long request;
    synchronized (lock) {
      if (closed || state.busy || state.status != Status.LOGIN_REQUIRED) return;
      request = ++epoch; grant = null;
      state = new State(Status.LOGIN_REQUIRED, true, "Signing in…", null, null);
    }
    changed();
    submitValidation(request, true, username.trim(), password);
  }
  public void revalidate() {
    final long request;
    synchronized (lock) {
      if (closed || !started || state.busy || state.status == Status.LOGIN_REQUIRED
          || state.status == Status.LOGOUT_PENDING) return;
      request = ++epoch;
      state = new State(state.status, true, "Checking session…", state.username, state.incarnation);
    }
    changed();
    submitValidation(request, false, null, null);
  }
  /** Retry restore/network validation, or the pending server logout; never replays an uncertain refresh. */
  public void retry() {
    if (state.status == Status.LOGOUT_PENDING) { logout(); return; }
    final long request;
    synchronized (lock) {
      if (closed || state.busy) return;
      request = ++epoch;
      state = new State(Status.RESTORING, true, "Checking session…", null, null);
    }
    changed(); submitValidation(request, false, null, null);
  }
  private void submitValidation(long request, boolean login, String username, String password) {
    worker.execute(() -> {
      try {
        if (flags.logoutPending()) { performLogout(request); return; }
        AuthBackend api = backend();
        Session next = login ? api.login(username, password) : session;
        if (next == null) {
          if (!api.hasRefresh()) {
            finishSignedOut(request, "Sign in with an ADMIN account."); return;
          }
          next = api.refresh();
        } else if (!login && due(next)) next = api.refresh();
        if (!current(request)) return;
        if (next == null || next.accessToken == null || next.accessToken.isEmpty())
          throw new IOException("Invalid identity response");
        synchronized (lock) {
          if (epoch == request && !closed && grant == null) session = next;
        }
        Session.User user;
        try { user = api.me(next.accessToken); }
        catch (ApiFailure failure) {
          if (failure.status != 401) throw failure;
          next = api.refresh(); user = api.me(next.accessToken);
        }
        validate(next, user);
        Session copy = new Session();
        copy.accessToken = next.accessToken; copy.expiresAt = next.expiresAt;
        copy.user = new Session.User(); copy.user.id = user.id; copy.user.username = user.username;
        copy.user.enabled = user.enabled; copy.user.role = user.role; copy.user.version = user.version;
        publish(request, copy);
      } catch (AdminRequired rejected) {
        if (!current(request)) return;
        try {
          flags.logoutPending(true);
          backend().logout(); flags.logoutPending(false);
          finishSignedOut(request, "An authenticated ADMIN account is required.");
        } catch (Exception failure) { logoutPending(request); }
      } catch (Exception failure) {
        if (!current(request)) return;
        if (failure instanceof ApiFailure && ((ApiFailure) failure).status == 401 && !login) {
          try {
            backend().clearCredentials(); flags.logoutPending(false);
            finishSignedOut(request, "Session expired or revoked. Sign in again.");
          } catch (RuntimeException storage) { logoutPending(request); }
        } else {
          String message = failure instanceof ApiFailure && ((ApiFailure) failure).status == 401
              ? "Invalid username or password."
              : failure instanceof ApiFailure && ((ApiFailure) failure).status == 429
                  ? "Too many attempts. Wait a minute before trying again."
              : recoveryUncertain()
                  ? "Refresh outcome unconfirmed. Sign out before signing in again. No refresh was replayed."
              : failure instanceof ApiFailure && ((ApiFailure) failure).status == 403
                  ? "Backend security check rejected the request. Retry to obtain a new security token."
              : failure instanceof IOException
                  ? "Backend unavailable. Session is not verified; retry when connected."
                  : "Session could not be verified or secure storage is unavailable.";
          synchronized (lock) {
            if (epoch != request || closed) return;
            grant = null;
            boolean recoverable = !login || backend != null && backend.hasRefresh();
            state = new State(recoverable ? Status.UNVERIFIED : Status.LOGIN_REQUIRED, false, message, null, null);
          }
          changed();
        }
      }
    });
  }
  private boolean recoveryUncertain() {
    try { return flags.refreshUncertain(); } catch (RuntimeException unavailable) { return true; }
  }

  private boolean due(Session candidate) {
    try { return Instant.parse(candidate.expiresAt).toEpochMilli() <= clock.millis() + 30000; }
    catch (RuntimeException invalid) { return true; }
  }
  private static final class AdminRequired extends IOException {}
  private void validate(Session candidate, Session.User user) throws IOException {
    if (candidate == null || candidate.accessToken == null || candidate.accessToken.isEmpty()
        || candidate.user == null || user == null || user.id == null || user.username == null
        || user.id.trim().isEmpty() || user.username.trim().isEmpty()
        || !user.id.equals(candidate.user.id)) throw new IOException("Invalid identity response");
    if (!user.enabled || !"ADMIN".equals(user.role)) throw new AdminRequired();
    if (Instant.parse(candidate.expiresAt).toEpochMilli() <= clock.millis())
      throw new IOException("Expired identity response");
  }
  private void publish(long request, Session next) {
    synchronized (lock) {
      if (epoch != request || closed) return;
      Grant old = grant;
      String key = old != null && !expired(old) && old.id.equals(next.user.id)
          && Objects.equals(old.version, next.user.version) ? old.key : UUID.randomUUID().toString();
      session = next;
      long deadline = Math.min(Instant.parse(next.expiresAt).toEpochMilli(), clock.millis() + 60000);
      grant = new Grant(key, next, deadline, Math.max(1, deadline - clock.millis()));
      state = new State(Status.AUTHENTICATED, false, "", next.user.username, key);
      if (expiry != null) expiry.cancel(false);
      expiry = timer.schedule(this::expireIfNeeded, Math.max(1, deadline - clock.millis()), TimeUnit.MILLISECONDS);
    }
    changed();
  }
  private boolean expired(Grant candidate) {
    return candidate.deadline <= clock.millis() || System.nanoTime() - candidate.monotonicDeadline >= 0;
  }

  public void expireIfNeeded() {
    boolean notify = false;
    synchronized (lock) {
      if (grant != null && expired(grant)) {
        grant = null;
        state = new State(Status.UNVERIFIED, state.busy, "Session verification expired. Reconnect to verify.", null, null);
        notify = true;
      }
    }
    if (notify) changed();
  }
  public String adminSessionKey() {
    expireIfNeeded();
    Grant snapshot = grant;
    return snapshot == null || expired(snapshot) ? null : snapshot.key;
  }
  public boolean isAdmin() { return adminSessionKey() != null; }
  /** For future protected API calls; server authorization must still be enforced. */
  public String bearer() throws IOException {
    synchronized (lock) {
      if (grant == null || expired(grant) || session == null)
        throw new ApiFailure(401, "A verified ADMIN session is required.");
      return "Bearer " + session.accessToken;
    }
  }
  @FunctionalInterface public interface AuthorizedRequest<T> {
    T run(AuthBackend backend, String bearer) throws IOException;
  }

  /** Serialized with refresh/logout; never retries a potentially completed write. */
  public <T> CompletableFuture<T> authorized(String expectedKey, AuthorizedRequest<T> operation) {
    CompletableFuture<T> result = new CompletableFuture<>();
    if (expectedKey == null || !expectedKey.equals(adminSessionKey())) {
      result.completeExceptionally(new ApiFailure(401, "A verified ADMIN session is required."));
      return result;
    }
    worker.execute(() -> {
      try {
        if (!expectedKey.equals(adminSessionKey())) throw new ApiFailure(401, "Session changed.");
        T value = operation.run(backend(), bearer());
        if (!expectedKey.equals(adminSessionKey())) throw new ApiFailure(401, "Session changed.");
        result.complete(value);
      } catch (Exception failure) {
        if (failure instanceof ApiFailure
            && (((ApiFailure) failure).status == 401 || ((ApiFailure) failure).status == 403)) {
          boolean notify = false;
          synchronized (lock) {
            if (grant != null && expectedKey.equals(grant.key)) {
              grant = null;
              state = new State(Status.UNVERIFIED, false, "Session must be verified again.", null, null);
              notify = true;
            }
          }
          if (notify) { changed(); revalidate(); }
        }
        result.completeExceptionally(failure);
      }
    });
    return result;
  }

  public void logout() {
    final long request;
    synchronized (lock) {
      if (closed) return;
      request = ++epoch; grant = null;
      state = new State(Status.LOGGING_OUT, true, "Signing out…", null, null);
    }
    changed(); // Revokes printer leases immediately, even if a login is still in flight.
    worker.execute(() -> {
      if (!current(request)) return;
      try { flags.logoutPending(true); performLogout(request); }
      catch (Exception failure) { logoutPending(request); }
    });
  }
  private void performLogout(long request) {
    try {
      session = null;
      backend().logout(); flags.logoutPending(false);
      finishSignedOut(request, "Signed out.");
    } catch (Exception failure) { logoutPending(request); }
  }
  private void logoutPending(long request) {
    synchronized (lock) {
      if (epoch != request || closed) return;
      grant = null; session = null;
      state = new State(Status.LOGOUT_PENDING, false, "Sign-out could not be confirmed. Access is blocked; retry sign-out.", null, null);
    }
    changed();
  }
  private void finishSignedOut(long request, String message) {
    synchronized (lock) {
      if (epoch != request || closed) return;
      grant = null; session = null;
      state = new State(Status.LOGIN_REQUIRED, false, message, null, null);
    }
    changed();
  }
  private boolean current(long request) { synchronized (lock) { return !closed && epoch == request; } }
  @Override public void close() {
    synchronized (lock) { closed = true; epoch++; grant = null; }
    changed(); timer.shutdownNow(); worker.shutdownNow(); listeners.clear();
  }
}
