package dev.techlabs.staffplatform;

import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.printing.KitchenDocketService;
import dev.techlabs.staffplatform.printing.auth.PrinterAuthorization;
import dev.techlabs.staffplatform.printing.connection.PrinterConnection;
import dev.techlabs.staffplatform.printing.connection.PrinterConnectionManager;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import static org.junit.Assert.*;

public class KitchenDocketServiceTest {
  static final class Auth implements PrinterAuthorization {
    volatile String key = "session";
    public String sessionKey(Operation operation) { return key; }
    public AutoCloseable observe(Runnable listener) { return () -> {}; }
  }
  static final class Store implements PrinterConfigurationRepository.Store {
    String json;
    Store(PrinterProfile... profiles) {
      json = "{\"schemaVersion\":1,\"profiles\":" + new Gson().toJson(profiles) + "}";
    }
    public String read() { return json; }
    public boolean write(String value) { json = value; return true; }
  }
  static PrinterProfile profile() {
    PrinterProfile p = new PrinterProfile();
    p.name = "Kitchen"; p.endpoint = "printer.test"; p.driver = "escpos";
    p.compatibilityConfirmed = true;
    return p;
  }
  static Order order() {
    return new Order("id", "123", "ACCEPTED", 1, "PAY_AT_RESTAURANT", null, Collections.emptyList());
  }
  ScheduledExecutorService timer;
  @Before public void setUp() { timer = Executors.newSingleThreadScheduledExecutor(); }
  @After public void tearDown() { timer.shutdownNow(); }
  KitchenDocketService service(Auth auth, Store store, PrinterConnectionManager manager) {
    return new KitchenDocketService(new PrinterConfigurationRepository(store, auth),
        manager, Runnable::run, timer, auth);
  }
  @Test public void authorizedDocketSendsOnceAndClosesConnection() {
    Auth auth = new Auth(); AtomicInteger sends = new AtomicInteger(), closes = new AtomicInteger();
    AtomicReference<String> result = new AtomicReference<>();
    KitchenDocketService printer = service(auth, new Store(profile()), p -> new PrinterConnection() {
      public void send(byte[] bytes) { assertTrue(bytes.length > 0); sends.incrementAndGet(); }
      public void close() { closes.incrementAndGet(); }
    });
    assertTrue(printer.print(order(), "15", result::set));
    assertEquals(1, sends.get()); assertEquals(1, closes.get());
    assertTrue(result.get().contains("not device-confirmed"));
  }
  @Test public void detailedAutomaticAndManualJobsUsePersistedSnapshotAtBothWidths() {
    Order snapshot = new Gson().fromJson("{\"id\":\"id\",\"reference\":\"123\",\"status\":\"ACCEPTED\",\"totalMinor\":9833,\"financialSnapshot\":{\"baseTotalMinor\":8550,\"holidayName\":\"Christmas Day\",\"holidaySurchargePercentage\":15.00,\"holidaySurchargeMinor\":1283},\"items\":[]}", Order.class);
    for (int width : new int[]{58, 80}) {
      PrinterProfile configured = profile();
      configured.paperWidth = width;
      configured.docketFormat = "DETAILED_ONLINE";
      List<String> sent = new ArrayList<>();
      KitchenDocketService printer = service(new Auth(), new Store(configured), p -> new PrinterConnection() {
        public void send(byte[] bytes) { sent.add(new String(bytes, java.nio.charset.StandardCharsets.US_ASCII)); }
        public void close() {}
      });
      assertTrue(printer.print(snapshot, "15", ignored -> {}));
      assertTrue(printer.print(snapshot, null, ignored -> {}));
      assertEquals(2, sent.size());
      for (String docket : sent) {
        assertTrue(docket.contains("Christmas Day"));
        assertTrue(docket.contains("Holiday surcharge (15%)"));
        assertTrue(docket.contains("$85.50"));
        assertTrue(docket.contains("$12.83"));
        assertTrue(docket.contains("$98.33"));
      }
    }
  }
  @Test public void deniedOrRevokedSessionNeverSends() {
    Auth auth = new Auth(); AtomicInteger opens = new AtomicInteger(), sends = new AtomicInteger();
    AtomicReference<String> result = new AtomicReference<>(); auth.key = null;
    KitchenDocketService denied = service(auth, new Store(profile()), p -> { opens.incrementAndGet(); return null; });
    assertTrue(denied.print(order(), "15", result::set));
    assertEquals(0, opens.get());
    auth.key = "session";
    KitchenDocketService revoked = service(auth, new Store(profile()), p -> {
      opens.incrementAndGet(); auth.key = null;
      return new PrinterConnection() {
        public void send(byte[] bytes) { sends.incrementAndGet(); }
        public void close() {}
      };
    });
    assertTrue(revoked.print(order(), "15", result::set));
    assertEquals(1, opens.get()); assertEquals(0, sends.get());
    assertTrue(result.get().contains("failed"));
  }
  @Test public void missingProfileAndSendFailureAreNotRetried() {
    Auth auth = new Auth(); AtomicInteger opens = new AtomicInteger(), sends = new AtomicInteger();
    AtomicReference<String> result = new AtomicReference<>();
    KitchenDocketService empty = service(auth, new Store(), p -> { opens.incrementAndGet(); return null; });
    assertTrue(empty.print(order(), "15", result::set));
    assertEquals(0, opens.get()); assertTrue(result.get().contains("No enabled Kitchen"));
    KitchenDocketService failing = service(auth, new Store(profile()), p -> {
      opens.incrementAndGet();
      return new PrinterConnection() {
        public void send(byte[] bytes) throws IOException { sends.incrementAndGet(); throw new IOException("lost"); }
        public void close() {}
      };
    });
    assertTrue(failing.print(order(), "15", result::set));
    assertEquals(1, opens.get()); assertEquals(1, sends.get());
    assertTrue(result.get().contains("outcome uncertain"));
  }
}
