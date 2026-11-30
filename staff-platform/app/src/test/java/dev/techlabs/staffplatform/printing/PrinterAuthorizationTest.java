package dev.techlabs.staffplatform.printing;

import dev.techlabs.staffplatform.printing.auth.*;
import dev.techlabs.staffplatform.printing.connection.*;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.diagnostics.PrinterDiagnostics;
import dev.techlabs.staffplatform.printing.discovery.*;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import org.junit.*;
import static org.junit.Assert.*;
import static dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.Operation.*;

/** Authorization tests use counters, deterministic queues and fake I/O only. */
public class PrinterAuthorizationTest {
  private final TestPrinterAuthorization auth = new TestPrinterAuthorization(true);
  private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
  private final AtomicInteger opens = new AtomicInteger(), sends = new AtomicInteger(), closes = new AtomicInteger();
  private final AtomicReference<String> result = new AtomicReference<>();
  private final PrinterConnectionManager fake = p -> {
    opens.incrementAndGet();
    return new PrinterConnection() {
      public void send(byte[] bytes) { sends.incrementAndGet(); }
      public void close() { closes.incrementAndGet(); }
    };
  };
  private static class Store implements PrinterConfigurationRepository.Store {
    String json = "{\"schemaVersion\":1,\"profiles\":[]}";
    int writes;
    Runnable reading = () -> {};
    public String read() { reading.run(); return json; }
    public boolean write(String value) { writes++; json = value; return true; }
  }
  private PrinterProfile profile() {
    PrinterProfile p = new PrinterProfile();
    p.name = "Fake"; p.endpoint = "192.0.2.1"; p.driver = "escpos"; p.compatibilityConfirmed = true;
    return p;
  }
  private PrinterDiagnostics diagnostics(Executor executor) {
    return new PrinterDiagnostics(fake, executor, timer, 1000, auth);
  }
  @After public void cleanup() { timer.shutdownNow(); }

  @Test public void repositoryDefaultsToDenyAndMakesNoChanges() {
    Store store = new Store();
    PrinterConfigurationRepository repository = new PrinterConfigurationRepository(store);
    String before = store.json;
    assertThrows(SecurityException.class, () -> repository.save(Collections.singletonList(profile())));
    assertEquals(0, store.writes); assertEquals(before, store.json);
  }
  @Test public void deniedConnectionsNeverOpenTransport() {
    AuthorizedPrinterConnections connections = new AuthorizedPrinterConnections(fake, PrinterAuthorization.DENY_ALL);
    assertThrows(SecurityException.class, () -> connections.open(profile()));
    assertEquals(0, opens.get()); assertEquals(0, sends.get());
  }
  @Test public void diagnosticsDefaultToDenyEvenWithTrueCallerCallback() {
    PrinterDiagnostics diagnostics = new PrinterDiagnostics(fake, Runnable::run, timer);
    for (boolean print : new boolean[]{false, true})
      assertTrue(diagnostics.run(profile(), print, () -> true, s -> fail("Denied journal"), result::set));
    assertEquals(PrinterAccess.DENIED, result.get());
    assertEquals(0, opens.get()); assertEquals(0, sends.get()); assertFalse(diagnostics.busy());
  }
  @Test public void everyDiagnosticPermissionIsCheckedBeforeOpening() {
    for (PrinterAuthorization.Operation operation : new PrinterAuthorization.Operation[]{DIAGNOSE, CONNECT, PRINT}) {
      TestPrinterAuthorization denied = new TestPrinterAuthorization(true);
      denied.deny(operation);
      PrinterDiagnostics d = new PrinterDiagnostics(fake, Runnable::run, timer, 1000, denied);
      d.run(profile(), true, () -> true, s -> fail("Denied journal"), result::set);
      assertEquals(PrinterAccess.DENIED, result.get());
    }
    assertEquals(0, opens.get()); assertEquals(0, sends.get());
  }
  @Test public void queuedRequestCannotRunUnderAReplacementSession() {
    AtomicReference<Runnable> pending = new AtomicReference<>();
    PrinterDiagnostics d = diagnostics(pending::set);
    d.run(profile(), true, () -> true, s -> fail("Old session journal"), result::set);
    auth.revoke(); auth.newSession();
    pending.get().run();
    assertEquals(0, opens.get()); assertEquals(0, sends.get());
    assertEquals(PrinterAccess.DENIED, result.get());
  }
  @Test public void revokedBeforeRequestBeginsIsDenied() {
    auth.revoke();
    diagnostics(Runnable::run).run(profile(), false, () -> true, s -> fail("Journal"), result::set);
    assertEquals(0, opens.get()); assertEquals(PrinterAccess.DENIED, result.get());
  }
  @Test public void revocationDuringConnectionClosesItWithoutSending() {
    PrinterDiagnostics d = new PrinterDiagnostics(p -> {
      PrinterConnection c = fake.open(p); auth.revoke(); return c;
    }, Runnable::run, timer, 1000, auth);
    d.run(profile(), true, () -> true, s -> fail("Journal after revocation"), result::set);
    assertEquals(1, opens.get()); assertEquals(0, sends.get()); assertEquals(1, closes.get());
    assertEquals(0, auth.subscriptions());
  }
  @Test public void revocationDuringJournalPreventsSend() {
    diagnostics(Runnable::run).run(profile(), true, () -> true, s -> auth.revoke(), result::set);
    assertEquals(1, opens.get()); assertEquals(0, sends.get()); assertEquals(1, closes.get());
    assertEquals(PrinterAccess.DENIED, result.get()); assertEquals(0, auth.subscriptions());
  }
  @Test public void connectionCannotSendWithoutPrintPermission() throws Exception {
    auth.deny(PRINT);
    try (PrinterConnection c = new AuthorizedPrinterConnections(fake, auth).open(profile())) {
      assertThrows(SecurityException.class, () -> c.send(new byte[]{1}));
    }
    assertEquals(1, opens.get()); assertEquals(0, sends.get()); assertEquals(0, auth.subscriptions());
  }
  @Test public void repositoryRechecksAfterValidationBeforeCommit() {
    Store store = new Store();
    store.reading = auth::revoke;
    PrinterConfigurationRepository repository = new PrinterConfigurationRepository(store, auth);
    assertThrows(SecurityException.class, () -> repository.save(Collections.singletonList(profile())));
    assertEquals(0, store.writes);
    assertEquals("{\"schemaVersion\":1,\"profiles\":[]}", store.json);
  }
  @Test public void queuedConfigurationCannotUseNewLogin() {
    Store store = new Store();
    PrinterAccess.Lease old = PrinterAccess.acquire(auth, CONFIGURE);
    auth.revoke(); auth.newSession();
    assertThrows(SecurityException.class, () ->
        new PrinterConfigurationRepository(store, auth).save(Collections.singletonList(profile()), old));
    assertEquals(0, store.writes);
  }
  @Test public void deniedDiscoveryNeverConstructsOrStartsTransport() {
    AtomicInteger factories = new AtomicInteger();
    PrinterDiscovery discovery = new AuthorizedPrinterDiscovery(PrinterAuthorization.DENY_ALL,
        allowed -> { factories.incrementAndGet(); throw new AssertionError("Hardware factory called"); }, Runnable::run);
    discovery.start(device -> fail("Denied result"), result::set);
    assertEquals(0, factories.get()); assertEquals(PrinterAccess.DENIED, result.get());
  }
  @Test public void discoveryRevocationStopsAndSuppressesOldSessionCallbacks() {
    AtomicInteger starts = new AtomicInteger(), stops = new AtomicInteger(), found = new AtomicInteger();
    AtomicReference<Consumer<PrinterDiscovery.Device>> callback = new AtomicReference<>();
    PrinterDiscovery discovery = new AuthorizedPrinterDiscovery(auth, allowed -> new PrinterDiscovery() {
      public void start(Consumer<Device> devices, Consumer<String> status) {
        assertTrue(allowed.getAsBoolean()); starts.incrementAndGet(); callback.set(devices);
      }
      public void stop() { stops.incrementAndGet(); }
    }, Runnable::run);
    discovery.start(d -> found.incrementAndGet(), result::set);
    Consumer<PrinterDiscovery.Device> old = callback.get();
    old.accept(new PrinterDiscovery.Device("Fake", "192.0.2.1", "", "LAN", 9100));
    assertEquals(1, found.get());
    auth.revoke(); auth.newSession();
    old.accept(new PrinterDiscovery.Device("Stale", "192.0.2.2", "", "LAN", 9100));
    assertEquals(1, starts.get()); assertEquals(1, stops.get()); assertEquals(1, found.get());
    assertEquals(0, auth.subscriptions());
    discovery.stop();
  }
  @Test public void discoveryStopDisposesSubscriptionAndPendingCallbacks() {
    AtomicReference<Runnable> queued = new AtomicReference<>();
    AtomicInteger found = new AtomicInteger();
    PrinterDiscovery discovery = new AuthorizedPrinterDiscovery(auth, allowed -> new PrinterDiscovery() {
      public void start(Consumer<Device> devices, Consumer<String> status) {
        devices.accept(new Device("Fake", "", "", "LAN", 9100));
      }
      public void stop() {}
    }, queued::set);
    discovery.start(d -> found.incrementAndGet(), result::set);
    discovery.stop();
    queued.get().run();
    assertEquals(0, found.get()); assertEquals(0, auth.subscriptions());
  }
  @Test public void revocationDuringWriteClosesConnectionAndReportsUncertainWithoutRetry() throws Exception {
    ExecutorService worker = Executors.newSingleThreadExecutor();
    CountDownLatch writing = new CountDownLatch(1), closed = new CountDownLatch(1), finished = new CountDownLatch(1);
    try {
      PrinterDiagnostics d = new PrinterDiagnostics(p -> new PrinterConnection() {
        public void send(byte[] bytes) throws IOException {
          sends.incrementAndGet(); writing.countDown();
          try { if (!closed.await(3, TimeUnit.SECONDS)) throw new IOException("Not closed"); }
          catch (InterruptedException e) { Thread.currentThread().interrupt(); }
          throw new IOException("Revoked during send");
        }
        public void close() { closes.incrementAndGet(); closed.countDown(); }
      }, worker, timer, 2000, auth);
      d.run(profile(), true, () -> true, s -> {}, s -> { result.set(s); finished.countDown(); });
      assertTrue(writing.await(2, TimeUnit.SECONDS)); auth.revoke();
      assertTrue(finished.await(3, TimeUnit.SECONDS));
      assertEquals(1, sends.get()); assertEquals(1, closes.get());
      assertTrue(result.get().startsWith("Uncertain transmission")); assertEquals(0, auth.subscriptions());
    } finally { worker.shutdownNow(); }
  }
  @Test public void executorRejectionReleasesBusyStateWithoutIo() {
    PrinterDiagnostics d = diagnostics(r -> { throw new RejectedExecutionException(); });
    assertTrue(d.run(profile(), false, () -> true, s -> {}, result::set));
    assertFalse(d.busy()); assertEquals(0, opens.get());
    assertTrue(result.get().contains("worker is closed"));
  }
}
