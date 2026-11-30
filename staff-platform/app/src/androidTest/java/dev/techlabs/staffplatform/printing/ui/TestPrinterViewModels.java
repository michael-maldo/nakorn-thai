package dev.techlabs.staffplatform.printing.ui;

import android.app.Application;
import android.content.Context;
import dev.techlabs.staffplatform.printing.auth.PrinterAuthorization;
import dev.techlabs.staffplatform.printing.connection.PrinterConnectionManager;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;

/** Package-local constructor access exists only in the instrumentation APK. */
public final class TestPrinterViewModels {
  public static PrinterManagementViewModel create(Application app, Context storage,
      PrinterConnectionManager fake, PrinterAuthorization authorization) {
    return new PrinterManagementViewModel(app,
        new PrinterConfigurationRepository(storage, authorization), fake, authorization);
  }
}
