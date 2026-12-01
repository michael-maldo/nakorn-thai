package dev.techlabs.staffplatform.auth;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnitRunner;

public final class StaffPlatformTestRunner extends AndroidJUnitRunner {
  @Override public void callActivityOnCreate(Activity activity, Bundle state) {
    if ("true".equals(InstrumentationRegistry.getArguments().getString("showSyntheticTestActivity"))) {
      activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
      if (Build.VERSION.SDK_INT >= 27) activity.setShowWhenLocked(true);
    }
    super.callActivityOnCreate(activity, state);
  }

  @Override public Application newApplication(ClassLoader loader, String name, Context context)
      throws InstantiationException, IllegalAccessException, ClassNotFoundException {
    return super.newApplication(loader, TestStaffApplication.class.getName(), context);
  }
}
