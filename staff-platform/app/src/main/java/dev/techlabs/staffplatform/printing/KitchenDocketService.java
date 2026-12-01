package dev.techlabs.staffplatform.printing;

import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.printing.connection.*;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.driver.*;
import dev.techlabs.staffplatform.printing.formatting.OrderDocketFormatter;
import dev.techlabs.staffplatform.printing.formatting.DetailedPickupDocketFormatter;
import dev.techlabs.staffplatform.printing.formatting.OnlineOrderDocketFormatter;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.net.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Uses the existing device-local Kitchen profile and transport; never retries an uncertain send. */
public final class KitchenDocketService implements KitchenDocketPrinter {
  private final PrinterConfigurationRepository profiles;
  private final PrinterConnectionManager connections;
  private final Executor executor;
  private final ScheduledExecutorService timer;
  private final AtomicBoolean busy = new AtomicBoolean();
  private final dev.techlabs.staffplatform.printing.auth.PrinterAuthorization authorization;

  public KitchenDocketService(PrinterConfigurationRepository profiles,
      PrinterConnectionManager connections, Executor executor, ScheduledExecutorService timer,
      dev.techlabs.staffplatform.printing.auth.PrinterAuthorization authorization) {
    this.profiles = profiles; this.connections = connections; this.executor = executor; this.timer = timer; this.authorization=authorization;
  }

  public boolean print(Order order, String pickupMinutes, Consumer<String> result) {
    return print(order, pickupMinutes, result, false);
  }

  public boolean printFoh(Order order, String pickupMinutes, Consumer<String> result) {
    return print(order, pickupMinutes, result, true);
  }

  private boolean print(Order order, String pickupMinutes, Consumer<String> result, boolean foh) {
    final dev.techlabs.staffplatform.printing.auth.PrinterAccess.Lease lease;
    try { lease=dev.techlabs.staffplatform.printing.auth.PrinterAccess.acquire(authorization,
        dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.Operation.CONNECT,
        dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.Operation.PRINT); }
    catch(SecurityException denied){result.accept(dev.techlabs.staffplatform.printing.auth.PrinterAccess.DENIED);return true;}
    if (!busy.compareAndSet(false, true)) return false;
    executor.execute(() -> {
      String outcome;
      String label = foh ? "FOH docket" : "Kitchen docket";
      boolean sending = false;
      try {
        lease.check();
        PrinterProfile profile = selectKitchenProfile(profiles);
        try (PrinterJobSerializer.Ownership ownership = PrinterJobSerializer.process().acquire(profile)) {
          lease.check();
          PrinterDriver driver = new PrinterDriverRegistry().get(profile.driver);
          if (!"LAN".equals(profile.type))
            throw new IllegalStateException("Kitchen docket printing requires a LAN/TCP printer profile.");
          if (!(driver instanceof EscPosPrinterDriver) || !driver.canPrint(profile))
            throw new IllegalStateException("Kitchen printer is not enabled for confirmed ESC/POS printing.");
          byte[] bytes = foh ? DetailedPickupDocketFormatter.formatFoh(profile, order)
              : formatDocket(profile, order, pickupMinutes);
          lease.check();
          try (PrinterConnection connection = connections.open(profile)) {
            ScheduledFuture<?> deadline = timer.schedule(() -> {
              try { connection.close(); } catch (Exception ignored) { }
            }, 8000, TimeUnit.MILLISECONDS);
            try { lease.check(); sending = true; connection.send(bytes); }
            finally { deadline.cancel(false); }
          }
          outcome = label + " sent for #" + reference(order) + ". Printer output is not device-confirmed.";
        }
      } catch (Exception failure) {
        if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
        outcome = sending
            ? label + " outcome uncertain for #" + reference(order) + ". Order acceptance remains saved. Inspect printer before using Reprint; no automatic retry."
            : label + " failed for #" + reference(order) + ": " + message(failure) + " Order acceptance remains saved.";
      }
      try { result.accept(outcome); } finally { busy.set(false); }
    });
    return true;
  }

  public static byte[] formatDocket(PrinterProfile profile, Order order, String pickupMinutes) {
    return "DETAILED_PICKUP".equals(profile.docketFormat)
        ? DetailedPickupDocketFormatter.format(profile, order)
        : "DETAILED_ONLINE".equals(profile.docketFormat)
            ? OnlineOrderDocketFormatter.format(profile, order, pickupMinutes)
            : OrderDocketFormatter.format(profile, order, pickupMinutes);
  }

  public static PrinterProfile selectKitchenProfile(PrinterConfigurationRepository profiles) {
    List<PrinterProfile> matches = new ArrayList<>();
    for (PrinterProfile profile : profiles.load())
      if ("Kitchen".equals(profile.assignment) && profile.enabled) matches.add(profile);
    if (matches.isEmpty()) throw new IllegalStateException("No enabled Kitchen printer is configured.");
    if (matches.size() > 1) throw new IllegalStateException("Multiple enabled Kitchen printers are configured; choose one in Printer Management.");
    return matches.get(0);
  }

  private static String message(Exception e) {
    if (e instanceof SocketTimeoutException) return "printer connection timed out";
    if (e instanceof ConnectException) return "printer connection was refused or unreachable";
    if (e instanceof NoRouteToHostException) return "printer host is unreachable";
    if (e instanceof UnknownHostException) return "printer hostname could not be resolved";
    return e.getMessage() == null ? "printer operation failed" : e.getMessage();
  }

  private static String reference(Order order) {
    return order == null || order.reference == null ? "unknown" : order.reference;
  }
}
