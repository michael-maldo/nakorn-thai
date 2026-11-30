package dev.techlabs.staffplatform.auth;

import android.app.Application;
import android.content.Context;
import androidx.test.runner.AndroidJUnitRunner;

public final class StaffPlatformTestRunner extends AndroidJUnitRunner {
  @Override public Application newApplication(ClassLoader loader, String name, Context context)
      throws InstantiationException, IllegalAccessException, ClassNotFoundException {
    return super.newApplication(loader, TestStaffApplication.class.getName(), context);
  }
}
