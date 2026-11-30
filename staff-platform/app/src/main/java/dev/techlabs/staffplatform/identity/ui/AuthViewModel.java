package dev.techlabs.staffplatform.identity.ui;

import android.app.Application;
import android.os.*;
import androidx.lifecycle.*;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.identity.data.SessionManager;

public final class AuthViewModel extends AndroidViewModel {
  private final SessionManager manager;
  private final MutableLiveData<SessionManager.State> mutable = new MutableLiveData<>();
  public final LiveData<SessionManager.State> state = mutable;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final AutoCloseable subscription;
  private volatile boolean closed;
  public AuthViewModel(Application application) {
    super(application);
    manager = ((StaffPlatformApplication) application).sessions();
    mutable.setValue(manager.state());
    subscription = manager.observe(() -> main.post(() -> {
      if (!closed) mutable.setValue(manager.state());
    }));
    mutable.setValue(manager.state());
  }
  public SessionManager sessions() { return manager; }
  public void login(String username, String password) { manager.login(username, password); }
  public void retry() { manager.retry(); }
  public void logout() { manager.logout(); }
  @Override protected void onCleared() {
    closed = true; main.removeCallbacksAndMessages(null);
    try { subscription.close(); } catch (Exception ignored) {}
  }
}
