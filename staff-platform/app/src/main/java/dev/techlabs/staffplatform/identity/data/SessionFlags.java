package dev.techlabs.staffplatform.identity.data;

/** Non-secret durable recovery flags. Production implementation uses private, backup-excluded prefs. */
public interface SessionFlags {
  boolean logoutPending();
  void logoutPending(boolean pending);
  boolean refreshUncertain();
  void refreshUncertain(boolean uncertain);
}
