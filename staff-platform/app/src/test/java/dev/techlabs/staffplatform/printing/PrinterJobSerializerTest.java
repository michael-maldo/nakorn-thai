package dev.techlabs.staffplatform.printing;

import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.printing.auth.PrinterAuthorization;
import dev.techlabs.staffplatform.printing.connection.PrinterConnection;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.diagnostics.PrinterDiagnostics;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;
import static org.junit.Assert.*;

/** Synthetic payloads and fake transports only. */
public class PrinterJobSerializerTest {
  static class Auth implements PrinterAuthorization {
    volatile String session = "admin";
    public String sessionKey(Operation op) { return session; }
    public AutoCloseable observe(Runnable listener) { return () -> {}; }
  }
  static PrinterProfile profile(String address) {
    PrinterProfile p = new PrinterProfile(); p.name="test"; p.endpoint=address;
    p.driver="escpos"; p.compatibilityConfirmed=true; return p;
  }
  static PrinterConfigurationRepository repo(PrinterProfile p, Auth auth) {
    return new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store() {
      public String read() { return "{\"schemaVersion\":1,\"profiles\":" + new Gson().toJson(Collections.singletonList(p)) + "}"; }
      public boolean write(String s) { return true; }
    }, auth);
  }
  @Test public void normalizedIdentityIgnoresProfileAndCase() {
    PrinterProfile a=profile("Printer.Local"), b=profile("printer.local");
    assertNotEquals(a.id,b.id);
    assertEquals(PrinterJobSerializer.endpointIdentity(a),PrinterJobSerializer.endpointIdentity(b));
    a=profile("192.168.001.010"); b=profile("192.168.1.10");
    assertEquals(PrinterJobSerializer.endpointIdentity(a),PrinterJobSerializer.endpointIdentity(b));
    a.type="CLASSIC"; b.type="BLE"; a.endpoint="AA:BB:CC:DD:EE:FF"; b.endpoint="aa:bb:cc:dd:ee:ff";
    assertEquals(PrinterJobSerializer.endpointIdentity(a),PrinterJobSerializer.endpointIdentity(b));
  }
  @Test public void diagnosticCannotInterruptExclusiveThreeSends() throws Exception {
    ExecutorService workers=Executors.newFixedThreadPool(2); ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    CountDownLatch first=new CountDownLatch(1), release=new CountDownLatch(1), done=new CountDownLatch(1), started=new CountDownLatch(1);
    List<String> events=Collections.synchronizedList(new ArrayList<>()); Auth auth=new Auth();
    PrinterProfile a=profile("Printer.Local"), b=profile("printer.local");
    try {
      Future<?> batch=workers.submit(() -> { try (PrinterJobSerializer.Ownership ignored=PrinterJobSerializer.process().acquire(a)) {
        events.add("1"); first.countDown(); assertTrue(release.await(3,TimeUnit.SECONDS)); events.add("2"); events.add("3");
      } catch (InterruptedException e) { throw new AssertionError(e); } });
      assertTrue(first.await(2,TimeUnit.SECONDS));
      PrinterDiagnostics diagnostic=new PrinterDiagnostics(p -> { events.add("open"); return new PrinterConnection() {
        public void send(byte[] bytes) { events.add("diagnostic"); }
        public void close() { }
      }; }, command -> workers.execute(() -> {started.countDown(); command.run();}),timer,8000,auth);
      assertTrue(diagnostic.run(b,true,()->true,s->{},s->done.countDown()));
      assertTrue(started.await(2,TimeUnit.SECONDS));
      assertFalse(done.await(150,TimeUnit.MILLISECONDS)); assertEquals(Collections.singletonList("1"),events);
      release.countDown(); batch.get(3,TimeUnit.SECONDS); assertTrue(done.await(3,TimeUnit.SECONDS));
      assertEquals(Arrays.asList("1","2","3","open","diagnostic"),events);
    } finally {release.countDown();workers.shutdownNow();timer.shutdownNow();}
  }
  @Test public void failureReleasesOwnershipAndNextJobRuns() throws Exception {
    PrinterProfile p=profile("printer.test");
    try { try (PrinterJobSerializer.Ownership ignored=PrinterJobSerializer.process().acquire(p)) {throw new IllegalStateException("failure");} }
    catch (IllegalStateException expected) { assertEquals("failure",expected.getMessage()); }
    ExecutorService executor=Executors.newSingleThreadExecutor();
    try {assertTrue(executor.submit(() -> {try(PrinterJobSerializer.Ownership ignored=PrinterJobSerializer.process().acquire(p)){return true;}}).get(2,TimeUnit.SECONDS));}
    finally {executor.shutdownNow();}
  }
  @Test public void kitchenAndDiagnosticsRecheckAuthorizationAfterWaiting() throws Exception {
    ExecutorService workers=Executors.newFixedThreadPool(2); ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    PrinterProfile p=profile("printer.test"); Auth auth=new Auth(); AtomicInteger opens=new AtomicInteger();
    CountDownLatch began=new CountDownLatch(2), done=new CountDownLatch(2);
    try (PrinterJobSerializer.Ownership ignored=PrinterJobSerializer.process().acquire(p)) {
      KitchenDocketService kitchen=new KitchenDocketService(repo(p,auth), q->{opens.incrementAndGet(); return null;},
          command->workers.execute(()->{began.countDown();command.run();}),timer,auth);
      PrinterDiagnostics diag=new PrinterDiagnostics(q->{opens.incrementAndGet();return null;},
          command->workers.execute(()->{began.countDown();command.run();}),timer,8000,auth);
      Order order=new Order("id","123","ACCEPTED",1,"PAY_AT_RESTAURANT",null,Collections.emptyList());
      assertTrue(kitchen.print(order,"15",s->done.countDown()));
      assertTrue(diag.run(p,true,()->true,s->{},s->done.countDown()));
      assertTrue(began.await(2,TimeUnit.SECONDS)); auth.session=null;
    } finally { }
    try { assertTrue(done.await(3,TimeUnit.SECONDS)); assertEquals(0,opens.get()); }
    finally {workers.shutdownNow();timer.shutdownNow();}
  }
  @Test public void kitchenTransmissionAndDiagnosticDoNotOverlap() throws Exception {
    ExecutorService workers=Executors.newFixedThreadPool(2); ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    PrinterProfile p=profile("printer.test"), alias=profile("PRINTER.TEST"); Auth auth=new Auth();
    CountDownLatch writing=new CountDownLatch(1), release=new CountDownLatch(1), done=new CountDownLatch(2), diagnosticStarted=new CountDownLatch(1);
    List<String> events=Collections.synchronizedList(new ArrayList<>());
    try {
      KitchenDocketService kitchen=new KitchenDocketService(repo(p,auth), q->new PrinterConnection() {
        public void send(byte[] bytes) throws java.io.IOException {
          events.add("order-start");writing.countDown();
          try {if(!release.await(3,TimeUnit.SECONDS))throw new java.io.IOException("timeout");}
          catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.IOException(e);}
          events.add("order-end");
        }
        public void close() {}
      },workers,timer,auth);
      PrinterDiagnostics diag=new PrinterDiagnostics(q->{events.add("diagnostic-open");return new PrinterConnection(){
        public void send(byte[] bytes){events.add("diagnostic-send");} public void close(){}
      };}, command->workers.execute(()->{diagnosticStarted.countDown();command.run();}),timer,8000,auth);
      Order order=new Order("id","123","ACCEPTED",1,"PAY_AT_RESTAURANT",null,Collections.emptyList());
      assertTrue(kitchen.print(order,"15",s->done.countDown())); assertTrue(writing.await(2,TimeUnit.SECONDS));
      assertTrue(diag.run(alias,true,()->true,s->{},s->done.countDown())); assertTrue(diagnosticStarted.await(2,TimeUnit.SECONDS));
      assertEquals(Collections.singletonList("order-start"),events);
      release.countDown(); assertTrue(done.await(3,TimeUnit.SECONDS));
      assertEquals(Arrays.asList("order-start","order-end","diagnostic-open","diagnostic-send"),events);
    } finally {release.countDown();workers.shutdownNow();timer.shutdownNow();}
  }

}
