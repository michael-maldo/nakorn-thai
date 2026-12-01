package dev.techlabs.staffplatform.printing;

import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.util.Locale;
import java.util.concurrent.locks.ReentrantLock;

/** Process-wide exclusive ownership of a printer job, including multi-send jobs.
 * A single fair gate conservatively serializes even endpoint aliases that cannot be resolved
 * reliably (for example a hostname and an IP address). Acquire only on a worker thread.
 */
public final class PrinterJobSerializer {
  private static final PrinterJobSerializer PROCESS = new PrinterJobSerializer();
  private final ReentrantLock gate = new ReentrantLock(true);

  public static PrinterJobSerializer process() { return PROCESS; }

  /** Canonical configured endpoint, never the profile id. No network lookup is performed. */
  public static String endpointIdentity(PrinterProfile profile) {
    if (profile == null || profile.type == null || profile.endpoint == null)
      throw new IllegalArgumentException("Printer endpoint required");
    String type = profile.type.trim().toUpperCase(Locale.ROOT);
    String endpoint = profile.endpoint.trim().toLowerCase(Locale.ROOT);
    if (endpoint.isEmpty()) throw new IllegalArgumentException("Printer endpoint required");
    if ("LAN".equals(type)) {
      PrinterProfile.validateEndpoint(endpoint, profile.port);
      if (endpoint.matches("[0-9.]+")) {
        String[] parts = endpoint.split("\\.");
        endpoint = Integer.parseInt(parts[0]) + "." + Integer.parseInt(parts[1]) + "."
            + Integer.parseInt(parts[2]) + "." + Integer.parseInt(parts[3]);
      } else if (endpoint.indexOf(':') >= 0 && endpoint.indexOf('%') < 0) {
        try { endpoint = java.net.InetAddress.getByName(endpoint).getHostAddress(); }
        catch (java.net.UnknownHostException e) { throw new IllegalArgumentException("Invalid IP address", e); }
      }
      return "lan:" + endpoint + ":" + profile.port;
    }
    if ("CLASSIC".equals(type) || "BLE".equals(type)) {
      if (!endpoint.matches("([0-9a-f]{2}:){5}[0-9a-f]{2}"))
        throw new IllegalArgumentException("Invalid Bluetooth endpoint");
      return "bluetooth:" + endpoint;
    }
    throw new IllegalArgumentException("Invalid printer transport");
  }

  // Package-private diagnostic for deterministic concurrency tests.
  boolean isQueued(Thread worker) { return gate.hasQueuedThread(worker); }

  /** Close on the acquiring thread, after every transmission in the operation has finished. */
  public Ownership acquire(PrinterProfile profile) throws InterruptedException {
    String endpoint = endpointIdentity(profile);
    gate.lockInterruptibly();
    return new Ownership(endpoint);
  }

  public final class Ownership implements AutoCloseable {
    public final String endpoint;
    private boolean closed;
    private Ownership(String endpoint) { this.endpoint = endpoint; }
    @Override public void close() {
      if (!closed) { gate.unlock(); closed = true; }
    }
  }
}
