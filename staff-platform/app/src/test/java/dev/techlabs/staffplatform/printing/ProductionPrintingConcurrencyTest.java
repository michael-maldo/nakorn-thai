package dev.techlabs.staffplatform.printing;

import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.ordering.printing.AutomaticPrintBatchExecutor;
import dev.techlabs.staffplatform.printing.auth.PrinterAuthorization;
import dev.techlabs.staffplatform.printing.auth.TestPrinterAuthorization;
import dev.techlabs.staffplatform.printing.formatting.TypographyComparisonDocketFormatter.ColumnMode;
import dev.techlabs.staffplatform.printing.connection.*;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.diagnostics.PrinterDiagnostics;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;
import static org.junit.Assert.*;

/** End-to-end worker contention tests using exclusively fake connections. */
public class ProductionPrintingConcurrencyTest {
  static final class Auth implements PrinterAuthorization {
    public String sessionKey(Operation operation){return "session";}
    public AutoCloseable observe(Runnable r){return ()->{};}
  }
  static final class Journal implements AutomaticPrintBatchExecutor.Journal {
    boolean registered; final String[] state={null,"QUEUED","QUEUED","QUEUED"};
    public synchronized boolean register(String b,String o,String d,long n){if(registered)return false;return registered=true;}
    public synchronized int claimNext(String b,String o,long n){for(int i=1;i<=3;i++){if("SENT".equals(state[i]))continue;if(!"QUEUED".equals(state[i]))return 0;state[i]="IN_PROGRESS";return i;}return 0;}
    public synchronized boolean finish(String b,String o,int c,String s,long n){if(!"IN_PROGRESS".equals(state[c]))return false;state[c]=s;return true;}
  }
  static Order order(String id){return new Order(id,id,"NEW",1,"PAY_AT_RESTAURANT",null,Collections.emptyList());}
  static PrinterProfile profile(){PrinterProfile p=new PrinterProfile();p.name="Kitchen";p.endpoint="printer.test";p.driver="escpos";p.compatibilityConfirmed=true;return p;}
  static PrinterConfigurationRepository repo(PrinterProfile p,Auth auth){
    return new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store(){
      public String read(){return "{\"schemaVersion\":1,\"profiles\":"+new Gson().toJson(Collections.singletonList(p))+"}";}
      public boolean write(String s){return true;}
    },auth);
  }
  static void queued(Thread worker) {
    long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
    while(!PrinterJobSerializer.process().isQueued(worker) && System.nanoTime()<deadline) Thread.yield();
    assertTrue("competing worker never queued on serializer",PrinterJobSerializer.process().isQueued(worker));
  }
  static final class Workers implements AutoCloseable {
    final ExecutorService pool=Executors.newSingleThreadExecutor(); final AtomicReference<Thread> thread=new AtomicReference<>();
    final CountDownLatch started=new CountDownLatch(1);
    Executor executor(){return task->pool.execute(()->{thread.set(Thread.currentThread());started.countDown();task.run();});}
    Thread worker() throws InterruptedException {assertTrue(started.await(3,TimeUnit.SECONDS));return thread.get();}
    public void close(){pool.shutdownNow();try{assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}}
  }
  enum Rival { BATCH, MANUAL, STANDARD, CALIBRATION }
  void compete(Rival rival,boolean failFirst) throws Exception {
    Auth auth=new Auth();PrinterProfile profile=profile();PrinterConfigurationRepository profiles=repo(profile,auth);
    ScheduledExecutorService timer=Executors.newScheduledThreadPool(1);
    CountDownLatch writing=new CountDownLatch(1),release=new CountDownLatch(1),done=new CountDownLatch(2);
    List<String> attempts=Collections.synchronizedList(new ArrayList<>());
    List<byte[]> aPayload=Collections.synchronizedList(new ArrayList<>()),bPayload=Collections.synchronizedList(new ArrayList<>());
    AtomicInteger aOpen=new AtomicInteger(),bOpen=new AtomicInteger(),closes=new AtomicInteger(),aWrites=new AtomicInteger(),bWrites=new AtomicInteger();
    AtomicReference<AutomaticPrintBatchExecutor.Result> aResult=new AtomicReference<>(),bResult=new AtomicReference<>();
    AtomicReference<String> otherResult=new AtomicReference<>();Journal aJournal=new Journal(),bJournal=new Journal();
    try(Workers aWorker=new Workers();Workers bWorker=new Workers()) {
      try {
      PrinterConnectionManager first=p->{aOpen.incrementAndGet();return new PrinterConnection(){
        public void send(byte[] bytes)throws IOException {
          int n=aWrites.incrementAndGet();attempts.add("A"+n);aPayload.add(bytes.clone());
          if(n==1){writing.countDown();try{if(!release.await(4,TimeUnit.SECONDS))throw new IOException("release timed out");}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}if(failFirst)throw new IOException("synthetic partial write");}
        }
        public void close(){closes.incrementAndGet();}
      };};
      PrinterConnectionManager second=p->{bOpen.incrementAndGet();return new PrinterConnection(){
        public void send(byte[] bytes){int n=bWrites.incrementAndGet();attempts.add(rival==Rival.BATCH?"B"+n:rival==Rival.MANUAL?"MANUAL":"DIAGNOSTIC");bPayload.add(bytes.clone());}
        public void close(){closes.incrementAndGet();}
      };};
      AutomaticPrintBatchExecutor a=new AutomaticPrintBatchExecutor(aJournal,profiles,first,auth,aWorker.executor(),timer,AutomaticPrintBatchExecutor::formatCopy);
      a.execute("backend",order("A"),"15",r->{aResult.set(r);done.countDown();});
      assertTrue("first send never started",writing.await(3,TimeUnit.SECONDS));
      switch(rival){
        case BATCH:
          new AutomaticPrintBatchExecutor(bJournal,profiles,second,auth,bWorker.executor(),timer,AutomaticPrintBatchExecutor::formatCopy)
              .execute("backend",order("B"),"15",r->{bResult.set(r);done.countDown();});break;
        case MANUAL:
          assertTrue(new KitchenDocketService(profiles,second,bWorker.executor(),timer,auth)
              .print(order("manual"),"15",r->{otherResult.set(r);done.countDown();}));break;
        default:
          PrinterDiagnostics diag=new PrinterDiagnostics(second,bWorker.executor(),timer,8000,auth);
          assertTrue(diag.run(profile,true,rival==Rival.CALIBRATION,true,()->true,s->{},r->{otherResult.set(r);done.countDown();}));
      }
      queued(bWorker.worker());
      assertEquals(0,bOpen.get());assertEquals(0,bWrites.get());assertEquals(Collections.singletonList("A1"),new ArrayList<>(attempts));
      release.countDown();assertTrue("operations did not finish",done.await(5,TimeUnit.SECONDS));
      List<String> expected=new ArrayList<>(failFirst?Collections.singletonList("A1"):Arrays.asList("A1","A2","A3"));
      if(rival==Rival.BATCH)expected.addAll(Arrays.asList("B1","B2","B3"));else expected.add(rival==Rival.MANUAL?"MANUAL":"DIAGNOSTIC");
      assertEquals(expected,attempts);assertEquals(failFirst?1:3,aWrites.get());assertEquals(rival==Rival.BATCH?3:1,bWrites.get());
      assertEquals(aOpen.get()+bOpen.get(),closes.get());
      assertEquals(failFirst?AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN:AutomaticPrintBatchExecutor.Status.SENT,aResult.get().status);
      if(failFirst){assertEquals("OUTCOME_UNKNOWN",aJournal.state[1]);assertEquals("QUEUED",aJournal.state[2]);assertEquals("QUEUED",aJournal.state[3]);}
      else {assertEquals(3,aResult.get().sentCopies);for(int i=1;i<=3;i++)assertEquals("SENT",aJournal.state[i]);assertFalse(Arrays.equals(aPayload.get(0),aPayload.get(1)));assertArrayEquals(aPayload.get(1),aPayload.get(2));}
      if(rival==Rival.BATCH){assertEquals(AutomaticPrintBatchExecutor.Status.SENT,bResult.get().status);assertEquals(3,bResult.get().sentCopies);for(int i=1;i<=3;i++)assertEquals("SENT",bJournal.state[i]);assertFalse(Arrays.equals(bPayload.get(0),bPayload.get(1)));assertArrayEquals(bPayload.get(1),bPayload.get(2));}
      else assertTrue(otherResult.get(),otherResult.get().contains(rival==Rival.CALIBRATION?"Calibration docket sent":rival==Rival.MANUAL?"Kitchen docket sent":"Sent to printer"));
      } finally {release.countDown();}
    } finally {timer.shutdownNow();assertTrue(timer.awaitTermination(5,TimeUnit.SECONDS));}
  }
  @Test public void comparisonWaitsForTheSharedSerializerAndRechecksAuthorization() throws Exception {
    TestPrinterAuthorization auth = new TestPrinterAuthorization(true);
    PrinterProfile profile = profile();
    ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    AtomicInteger opens = new AtomicInteger();
    AtomicReference<String> result = new AtomicReference<>();
    CountDownLatch done = new CountDownLatch(1);
    try (Workers worker = new Workers()) {
      PrinterDiagnostics diagnostic = new PrinterDiagnostics(p -> {
        opens.incrementAndGet();
        throw new AssertionError("The revoked comparison must not open a connection");
      }, worker.executor(), timer, 8000, auth);
      try (PrinterJobSerializer.Ownership held = PrinterJobSerializer.process().acquire(profile)) {
        assertTrue(diagnostic.run(profile, true, false, true, ColumnMode.STANDARD,
            () -> true, message -> fail(message), message -> {
              result.set(message);
              done.countDown();
            }));
        queued(worker.worker());
        assertEquals(0, opens.get());
        auth.revoke();
      }
      assertTrue(done.await(3, TimeUnit.SECONDS));
      assertTrue(result.get(), result.get().contains("denied"));
      assertEquals(0, opens.get());
    } finally {
      timer.shutdownNow();
    }
  }

  @Test public void independentBatchesAreContiguous() throws Exception {compete(Rival.BATCH,false);}
  @Test public void manualPrintWaitsForEntireBatch() throws Exception {compete(Rival.MANUAL,false);}
  @Test public void standardDiagnosticWaitsForEntireBatch() throws Exception {compete(Rival.STANDARD,false);}
  @Test public void calibrationDiagnosticWaitsForEntireBatch() throws Exception {compete(Rival.CALIBRATION,false);}
  @Test public void failedBatchReleasesWaitingManualPrint() throws Exception {compete(Rival.MANUAL,true);}
}
