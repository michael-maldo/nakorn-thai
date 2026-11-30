package dev.techlabs.staffplatform.printing.connection;

import android.bluetooth.*;
import android.content.Context;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.*;

public final class AndroidPrinterConnections implements PrinterConnectionManager {
  private final Context context;
  private final PrinterConnectionManager authorized;
  private final java.util.concurrent.ScheduledExecutorService timer;

  public AndroidPrinterConnections(Context c, java.util.concurrent.ScheduledExecutorService t) {
    this(c, t, dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.DENY_ALL);
  }

  public AndroidPrinterConnections(Context c, java.util.concurrent.ScheduledExecutorService t,
      dev.techlabs.staffplatform.printing.auth.PrinterAuthorization authorization) {
    context = c.getApplicationContext();
    timer = t;
    authorized = new AuthorizedPrinterConnections(this::openTransport, authorization);
  }

  private void requirePermission(String permission) throws IOException {
    if (androidx.core.content.ContextCompat.checkSelfPermission(context, permission)
        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
      throw new IOException("Permission required: " + permission);
    }
  }

  public PrinterConnection open(PrinterProfile p) throws IOException {
    return authorized.open(p);
  }

  private PrinterConnection openTransport(PrinterProfile p, java.util.function.BooleanSupplier allowed) throws IOException {
    if ("LAN".equals(p.type)) {
      if (android.os.Build.VERSION.SDK_INT >= 37) requirePermission(
          android.Manifest.permission.ACCESS_LOCAL_NETWORK);
      return new NetworkPrinterConnection(p, allowed);
    }
    if (android.os.Build.VERSION.SDK_INT >= 31) requirePermission(
        android.Manifest.permission.BLUETOOTH_CONNECT);
    if ("BLE".equals(p.type))
      throw new IOException("BLE discovery only: no supported GATT printing protocol selected");
    BluetoothManager m = context.getSystemService(BluetoothManager.class);
    return new BluetoothPrinterConnection(m == null ? null : m.getAdapter(), p.endpoint, timer, allowed);
  }
}
