package dev.techlabs.staffplatform.identity.data;

import android.content.Context;
import android.content.SharedPreferences;

public final class PrivateSessionFlags implements SessionFlags {
  private final SharedPreferences preferences;
  public PrivateSessionFlags(Context context) {
    preferences = context.getSharedPreferences("auth_recovery", Context.MODE_PRIVATE);
  }
  public boolean logoutPending() { return preferences.getBoolean("logout_pending", false); }
  public void logoutPending(boolean value) { write("logout_pending", value); }
  public boolean refreshUncertain() { return preferences.getBoolean("refresh_uncertain", false); }
  public void refreshUncertain(boolean value) { write("refresh_uncertain", value); }
  private void write(String key, boolean value) {
    if (!preferences.edit().putBoolean(key, value).commit())
      throw new IllegalStateException("Session recovery state could not be stored.");
  }
}
