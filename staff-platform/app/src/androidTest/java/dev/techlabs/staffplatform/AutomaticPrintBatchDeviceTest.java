package dev.techlabs.staffplatform;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.ordering.printing.*;
import dev.techlabs.staffplatform.printing.auth.PrinterAuthorization;
import dev.techlabs.staffplatform.printing.connection.PrinterConnection;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AutomaticPrintBatchDeviceTest {
  @Test public void sqliteBatchPersistsAndDoesNotRepeatAfterReopen() {
    Context context=ApplicationProvider.getApplicationContext();String db="batch-"+UUID.randomUUID()+".db";
    ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();AtomicInteger sends=new AtomicInteger();
    PrinterAuthorization auth=new PrinterAuthorization(){
      public String sessionKey(Operation o){return "admin";} public AutoCloseable observe(Runnable r){return ()->{};}
    };
    PrinterProfile p=new PrinterProfile();p.name="test";p.endpoint="printer.test";p.driver="escpos";p.compatibilityConfirmed=true;
    PrinterConfigurationRepository repo=new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store(){
      public String read(){return "{\"schemaVersion\":1,\"profiles\":"+new Gson().toJson(Collections.singletonList(p))+"}";}
      public boolean write(String s){return true;}
    },auth);
    Order order=new Order("id","123","NEW",1,"PAY_AT_RESTAURANT",null,Collections.emptyList());
    AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    try {
      AutomaticPrintLedger ledger=new AutomaticPrintLedger(context,db);
      AutomaticPrintBatchExecutor batch=new AutomaticPrintBatchExecutor(ledger,repo,q->new PrinterConnection(){public void send(byte[] b){sends.incrementAndGet();} public void close(){}},auth,Runnable::run,timer);
      batch.execute("backend",order,"15",result::set);assertEquals(AutomaticPrintBatchExecutor.Status.SENT,result.get().status);assertEquals(3,sends.get());
      ledger.close();ledger=new AutomaticPrintLedger(context,db);
      for(int i=1;i<=3;i++)assertEquals(AutomaticPrintLedger.SENT,ledger.state("backend","id",i));
      batch=new AutomaticPrintBatchExecutor(ledger,repo,q->new PrinterConnection(){public void send(byte[] b){sends.incrementAndGet();}public void close(){}},auth,Runnable::run,timer);
      batch.execute("backend",order,"15",result::set);assertEquals(AutomaticPrintBatchExecutor.Status.DUPLICATE,result.get().status);assertEquals(3,sends.get());ledger.close();
    } finally {timer.shutdownNow();context.deleteDatabase(db);}
  }
  @Test public void concurrentLedgerInstancesRegisterExactlyOnce() throws Exception {
    Context context=ApplicationProvider.getApplicationContext();String db="race-"+UUID.randomUUID()+".db";
    AutomaticPrintLedger one=new AutomaticPrintLedger(context,db),two=new AutomaticPrintLedger(context,db);
    ExecutorService workers=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);
    try {
      Callable<Boolean> a=()->{ready.countDown();if(!go.await(3,TimeUnit.SECONDS))throw new AssertionError();return one.register("backend","id","printer",1);};
      Callable<Boolean> b=()->{ready.countDown();if(!go.await(3,TimeUnit.SECONDS))throw new AssertionError();return two.register("backend","id","printer",1);};
      Future<Boolean> first=workers.submit(a),second=workers.submit(b);assertTrue(ready.await(3,TimeUnit.SECONDS));go.countDown();
      assertNotEquals(first.get(5,TimeUnit.SECONDS),second.get(5,TimeUnit.SECONDS));
      for(int i=1;i<=3;i++)assertEquals(AutomaticPrintLedger.QUEUED,one.state("backend","id",i));
    } finally {go.countDown();workers.shutdownNow();one.close();two.close();context.deleteDatabase(db);}
  }

  @Test
  @androidx.test.filters.SdkSuppress(minSdkVersion = 28)
  public void confirmedEpsonSendsOneFohAndTwoIdenticalKitchenRasterDockets() {
    Context context = ApplicationProvider.getApplicationContext();
    String database = "s5-" + UUID.randomUUID() + ".db";
    ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    var authorization = new dev.techlabs.staffplatform.printing.auth.TestPrinterAuthorization(true);
    Gson gson = new Gson();
    PrinterProfile profile = new PrinterProfile();
    profile.name = "Synthetic Epson";
    profile.endpoint = "192.0.2.1";
    profile.driver = "escpos";
    profile.compatibilityConfirmed = true;
    profile.tmM30iiTypographyConfirmed = true;
    profile.docketFormat = "DETAILED_PICKUP";
    PrinterConfigurationRepository profiles = new PrinterConfigurationRepository(
        new PrinterConfigurationRepository.Store() {
          public String read() {
            return "{\"schemaVersion\":1,\"profiles\":[" + gson.toJson(profile) + "]}";
          }
          public boolean write(String value) { return false; }
        }, authorization);
    Order order = gson.fromJson("{\"id\":\"s5\",\"reference\":\"S5\",\"status\":\"NEW\","
        + "\"currency\":\"AUD\",\"totalMinor\":2590,\"items\":[{\"quantity\":1,\"dishName\":\"Green Curry\","
        + "\"lineTotalMinor\":2590}]}", Order.class);
    List<byte[]> copies = new ArrayList<>();
    AtomicReference<AutomaticPrintBatchExecutor.Result> result = new AtomicReference<>();
    try (AutomaticPrintLedger ledger = new AutomaticPrintLedger(context, database)) {
      var batch = new AutomaticPrintBatchExecutor(ledger, profiles, p -> new PrinterConnection() {
        public void send(byte[] bytes) { copies.add(bytes.clone()); }
        public void close() {}
      }, authorization, Runnable::run, timer);
      batch.execute("synthetic", order, null, result::set);
      assertEquals(AutomaticPrintBatchExecutor.Status.SENT, result.get().status);
      assertEquals(3, copies.size());
      assertFalse(Arrays.equals(copies.get(0), copies.get(1)));
      assertArrayEquals(copies.get(1), copies.get(2));
      assertTrue(new String(copies.get(0), java.nio.charset.StandardCharsets.ISO_8859_1).contains("FOH COPY"));
      String kitchen = new String(copies.get(1), java.nio.charset.StandardCharsets.ISO_8859_1);
      assertTrue(kitchen.contains("KITCHEN COPY"));
      assertTrue(kitchen.contains("\u001d(L"));
      assertTrue(kitchen.endsWith("\u001dVB\u0000"));
      String payload = new String(copies.get(0), java.nio.charset.StandardCharsets.ISO_8859_1);
      assertTrue(payload.contains("\u001d(L"));
      assertTrue(payload.endsWith("\u001dVB\u0000"));
    } finally {
      timer.shutdownNow();
      context.deleteDatabase(database);
    }
  }
  @Test public void completedHistoricLedgerRecordStillSuppressesNewRoleBatch() {
    Context context = ApplicationProvider.getApplicationContext();
    String database = "historic-" + UUID.randomUUID() + ".db";
    var authorization = new dev.techlabs.staffplatform.printing.auth.TestPrinterAuthorization(true);
    var timer = Executors.newSingleThreadScheduledExecutor();
    try {
      try (AutomaticPrintLedger historic = new AutomaticPrintLedger(context, database)) {
        assertTrue(historic.register("backend", "old-order", "lan:printer.test:9100", 1));
        for (int copy = 1; copy <= 3; copy++) {
          assertEquals(copy, historic.claimNext("backend", "old-order", 2));
          assertTrue(historic.finish("backend", "old-order", copy, AutomaticPrintLedger.SENT, 3));
        }
      }
      PrinterProfile profile = new PrinterProfile();
      profile.name = "Fixture";
      profile.endpoint = "printer.test";
      profile.driver = "escpos";
      profile.compatibilityConfirmed = true;
      var repo = new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store() {
        public String read() {
          return "{\"schemaVersion\":1,\"profiles\":[" + new Gson().toJson(profile) + "]}";
        }
        public boolean write(String value) { return false; }
      }, authorization);
      try (AutomaticPrintLedger reopened = new AutomaticPrintLedger(context, database)) {
        var result = new AtomicReference<AutomaticPrintBatchExecutor.Result>();
        var batch = new AutomaticPrintBatchExecutor(reopened, repo, p -> {
          throw new AssertionError("Historic order was replayed");
        }, authorization, Runnable::run, timer);
        batch.execute("backend", new Order("old-order", "OLD", "NEW", 1, "PAY_AT_RESTAURANT", null, List.of()),
            null, result::set);
        assertEquals(AutomaticPrintBatchExecutor.Status.DUPLICATE, result.get().status);
        for (int copy = 1; copy <= 3; copy++) {
          assertEquals(AutomaticPrintLedger.SENT, reopened.state("backend", "old-order", copy));
        }
      }
    } finally {
      timer.shutdownNow();
      context.deleteDatabase(database);
    }
  }
}
