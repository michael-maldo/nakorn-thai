package dev.techlabs.staffplatform.printing.diagnostics;

import dev.techlabs.staffplatform.printing.connection.*;
import dev.techlabs.staffplatform.printing.PrinterJobSerializer;
import dev.techlabs.staffplatform.printing.driver.*;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import dev.techlabs.staffplatform.printing.formatting.TypographyComparisonDocketFormatter;
import dev.techlabs.staffplatform.printing.formatting.TypographyComparisonDocketFormatter.ColumnMode;
import java.time.Instant;
import dev.techlabs.staffplatform.printing.auth.*;
import static dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.Operation.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;

public final class PrinterDiagnostics {
  private final AtomicBoolean busy = new AtomicBoolean();
  private final PrinterConnectionManager connections;
  private final Executor executor;
  private final ScheduledExecutorService timer;
  private final long writeTimeoutMillis;
  private final PrinterAuthorization authorization;

  public PrinterDiagnostics(PrinterConnectionManager c, Executor e, ScheduledExecutorService t) {
    this(c, e, t, 8000);
  }

  public PrinterDiagnostics(
      PrinterConnectionManager c, Executor e, ScheduledExecutorService t, long timeoutMillis) {
    this(c, e, t, timeoutMillis, PrinterAuthorization.DENY_ALL);
  }

  public PrinterDiagnostics(PrinterConnectionManager c, Executor e, ScheduledExecutorService t,
      long timeoutMillis, PrinterAuthorization authorization) {
    if (timeoutMillis <= 0) throw new IllegalArgumentException("Timeout must be positive");
    writeTimeoutMillis = timeoutMillis;
    this.authorization = authorization;
    connections = new AuthorizedPrinterConnections(c, authorization);
    executor = e;
    timer = t;
  }

  public boolean busy() {
    return busy.get();
  }

  public boolean run(
      PrinterProfile p,
      boolean print,
      BooleanSupplier authorized,
      Consumer<String> beforeSend,
      Consumer<String> done) {
    return run(p, print, false, false, authorized, beforeSend, done);
  }

  public boolean run(PrinterProfile p, boolean print, boolean calibration, boolean modelConfirmed,
      BooleanSupplier authorized, Consumer<String> beforeSend, Consumer<String> done) {
    return run(p, print, calibration, modelConfirmed, null, authorized, beforeSend, done);
  }

  public boolean run(PrinterProfile p, boolean print, boolean calibration, boolean modelConfirmed,
      ColumnMode comparison, BooleanSupplier authorized, Consumer<String> beforeSend, Consumer<String> done) {
    if ((calibration || comparison != null) && (!print || !modelConfirmed)) {
      done.accept("Confirm the selected printer is an Epson TM-m30II.");
      return true;
    }
    if (!busy.compareAndSet(false, true)) return false;
    final PrinterAccess.Lease owner;
    try {
      owner = print ? PrinterAccess.acquire(authorization, DIAGNOSE, CONNECT, PRINT)
          : PrinterAccess.acquire(authorization, DIAGNOSE, CONNECT);
    } catch (RuntimeException denied) {
      busy.set(false);
      done.accept(PrinterAccess.DENIED);
      return true;
    }
    try {
      executor.execute(
        () -> {
          String result;
          boolean sending = false;
          try {
            owner.check();
            p.validate();
            if (!authorized.getAsBoolean())
              throw new IllegalStateException("Printer operation cancelled");
            if (!p.enabled) throw new IllegalStateException("Printer disabled");
            try (PrinterJobSerializer.Ownership ownership = PrinterJobSerializer.process().acquire(p)) {
            owner.check();
            if (!authorized.getAsBoolean()) throw new IllegalStateException("Printer operation cancelled");
            PrinterDriver driver = new PrinterDriverRegistry().get(p.driver);
            byte[] bytes = comparison != null ? TypographyComparisonDocketFormatter.format(p, comparison)
                : print ? (calibration
                ? dev.techlabs.staffplatform.printing.formatting.TypographyCalibrationDocketFormatter.format(p, Instant.now(), modelConfirmed)
                : driver.testDocket(p, Instant.now())) : null;
            owner.check();
            try (PrinterConnection connection = connections.open(p)) {
              owner.check();
              if (!authorized.getAsBoolean())
                throw new IllegalStateException("Printer screen closed; operation cancelled");
              if (print) {
                beforeSend.accept(
                    "Transmission started — outcome uncertain if interrupted. Inspect paper before"
                        + " retrying.");
                ScheduledFuture<?> deadline =
                    timer.schedule(
                        () -> {
                          try {
                            connection.close();
                          } catch (Exception ignored) {
                          }
                        },
                        writeTimeoutMillis,
                        TimeUnit.MILLISECONDS);
                try {
                  owner.check();
                  if (!authorized.getAsBoolean()) throw new SecurityException(PrinterAccess.DENIED);
                  sending = true;
                  connection.send(bytes);
                } finally {
                  deadline.cancel(false);
                }
                result = comparison != null ? "Typography comparison sent. Inspect physical output."
                    : calibration
                    ? "Calibration docket sent. Inspect physical output to verify fonts and formatting."
                    : "Sent to printer — physical output not confirmed. Protocol compatibility is"
                        + " operator-confirmed, not device-verified.";
              } else
                result =
                    "Transport reachable — protocol compatibility and physical printing not"
                        + " verified";
            }
            }
          } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            result =
                sending
                    ? "Uncertain transmission outcome — inspect printer before an explicit new"
                        + " test. No automatic retry."
                    : message(e);
          }
          busy.set(false);
          done.accept(result);
        });
    } catch (RejectedExecutionException stopped) {
      busy.set(false);
      done.accept("Printer operation cancelled: worker is closed");
    }
    return true;
  }

  private static String message(Exception e) {
    if (e instanceof SecurityException) return e.getMessage() == null ? PrinterAccess.DENIED : e.getMessage();
    if (e instanceof java.net.SocketTimeoutException) return "Connection timed out";
    if (e instanceof java.net.ConnectException) return "Connection refused or unreachable";
    if (e instanceof java.net.NoRouteToHostException) return "Host unreachable";
    if (e instanceof java.net.UnknownHostException) return "Host could not be resolved";
    return e.getMessage() == null ? "Printer operation failed" : e.getMessage();
  }
}
