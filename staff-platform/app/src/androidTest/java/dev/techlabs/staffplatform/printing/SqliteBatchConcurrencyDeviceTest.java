package dev.techlabs.staffplatform.printing;

import android.content.Context;
import android.database.Cursor;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.ordering.printing.AutomaticPrintBatchExecutor;
import dev.techlabs.staffplatform.ordering.printing.AutomaticPrintLedger;
import dev.techlabs.staffplatform.printing.auth.PrinterAuthorization;
import dev.techlabs.staffplatform.printing.connection.*;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SqliteBatchConcurrencyDeviceTest {
  private Context context; private String db; private AutomaticPrintLedger one,two;
  private ExecutorService aWorker,bWorker; private ScheduledExecutorService timer;
  private PrinterConfigurationRepository repo; private PrinterAuthorization auth;
  private final CountDownLatch firstSend=new CountDownLatch(1), release=new CountDownLatch(1), done=new CountDownLatch(2), aDone=new CountDownLatch(1);
  private final AtomicReference<Thread> bThread=new AtomicReference<>();
  private final AtomicInteger aOpen=new AtomicInteger(),bOpen=new AtomicInteger(),closed=new AtomicInteger(),aSends=new AtomicInteger(),bSends=new AtomicInteger();
  private final List<String> events=Collections.synchronizedList(new ArrayList<>());
  private final List<byte[]> aPayload=Collections.synchronizedList(new ArrayList<>()),bPayload=Collections.synchronizedList(new ArrayList<>());
  private final AtomicReference<AutomaticPrintBatchExecutor.Result> aResult=new AtomicReference<>(),bResult=new AtomicReference<>();
  @Before public void setUp() {
    context=ApplicationProvider.getApplicationContext(); db="executor-race-"+UUID.randomUUID()+".db";
    one=new AutomaticPrintLedger(context,db);two=new AutomaticPrintLedger(context,db);
    aWorker=Executors.newSingleThreadExecutor();bWorker=Executors.newSingleThreadExecutor();timer=Executors.newSingleThreadScheduledExecutor();
    auth=new PrinterAuthorization(){public String sessionKey(Operation o){return "admin";}public AutoCloseable observe(Runnable r){return ()->{};}};
    PrinterProfile p=new PrinterProfile();p.name="synthetic";p.endpoint="printer.test";p.driver="escpos";p.compatibilityConfirmed=true;
    repo=new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store(){public String read(){return "{\"schemaVersion\":1,\"profiles\":"+new Gson().toJson(Collections.singletonList(p))+"}";} public boolean write(String s){return true;}},auth);
  }
  @After public void tearDown() throws Exception {
    release.countDown();aWorker.shutdownNow();bWorker.shutdownNow();timer.shutdownNow();
    try {assertTrue(aWorker.awaitTermination(5,TimeUnit.SECONDS));assertTrue(bWorker.awaitTermination(5,TimeUnit.SECONDS));assertTrue(timer.awaitTermination(5,TimeUnit.SECONDS));}
    finally {if(one!=null)one.close();if(two!=null)two.close();context.deleteDatabase(db);}
  }
  private Order order(String id){return new Order(id,id,"NEW",1,"PAY_AT_RESTAURANT",null,Collections.emptyList());}
  private PrinterConnectionManager connections(boolean a,boolean pause,boolean failSecond){return p->{
    (a?aOpen:bOpen).incrementAndGet();return new PrinterConnection(){public void send(byte[] bytes)throws IOException {
      int n=(a?aSends:bSends).incrementAndGet();events.add((a?"A":"B")+n);(a?aPayload:bPayload).add(bytes.clone());
      if(a && pause && n==1){firstSend.countDown();try {if(!release.await(5,TimeUnit.SECONDS))throw new IOException("test timed out");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}}
      if(a && failSecond && n==2)throw new IOException("synthetic uncertain send");
    }public void close(){closed.incrementAndGet();}};};}
  private int count(AutomaticPrintLedger ledger,String table,String id){
    String where=id==null?"":" WHERE backend=? AND order_id=?";
    try(Cursor c=ledger.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM "+table+where,id==null?null:new String[]{"backend",id})){assertTrue(c.moveToFirst());return c.getInt(0);}
  }
  private void states(AutomaticPrintLedger ledger,String id,String a,String b,String c){
    assertEquals(a,ledger.state("backend",id,1));assertEquals(b,ledger.state("backend",id,2));assertEquals(c,ledger.state("backend",id,3));
  }
  private void waitQueued() throws Exception {
    long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);Thread t;
    while(((t=bThread.get())==null || !PrinterJobSerializer.process().isQueued(t)) && System.nanoTime()<deadline)Thread.yield();
    t=bThread.get();assertNotNull(t);assertTrue("second executor did not reach serializer",PrinterJobSerializer.process().isQueued(t));
  }
  private void startA(String id,boolean pause,boolean failSecond){
    new AutomaticPrintBatchExecutor(one,repo,connections(true,pause,failSecond),auth,aWorker,timer)
        .execute("backend",order(id),"15",r->{aResult.set(r);aDone.countDown();done.countDown();});
  }
  private void startB(String id){
    Executor tracked=command->bWorker.execute(()->{bThread.set(Thread.currentThread());command.run();});
    new AutomaticPrintBatchExecutor(two,repo,connections(false,false,false),auth,tracked,timer)
        .execute("backend",order(id),"15",r->{bResult.set(r);done.countDown();});
  }
  private void concurrent(boolean same)throws Exception{
    startA("A",true,false);assertTrue(firstSend.await(4,TimeUnit.SECONDS));startB(same?"A":"B");waitQueued();
    assertEquals(0,bOpen.get());assertEquals(0,bSends.get());assertEquals(Collections.singletonList("A1"),new ArrayList<>(events));
    release.countDown();assertTrue(done.await(6,TimeUnit.SECONDS));
    assertEquals(AutomaticPrintBatchExecutor.Status.SENT,aResult.get().status);assertEquals(3,aResult.get().sentCopies);
    assertEquals(same?AutomaticPrintBatchExecutor.Status.DUPLICATE:AutomaticPrintBatchExecutor.Status.SENT,bResult.get().status);
    assertEquals(3,aSends.get());assertEquals(same?0:3,bSends.get());assertEquals(aOpen.get()+bOpen.get(),closed.get());
    assertFalse(java.util.Arrays.equals(aPayload.get(0),aPayload.get(1)));assertArrayEquals(aPayload.get(1),aPayload.get(2));
    assertEquals(same?Arrays.asList("A1","A2","A3"):Arrays.asList("A1","A2","A3","B1","B2","B3"),events);
    assertEquals(same?1:2,count(one,"batches",null));assertEquals(same?3:6,count(one,"copies",null));
    assertEquals(1,count(one,"batches","A"));assertEquals(3,count(one,"copies","A"));states(one,"A","SENT","SENT","SENT");
    if(same){
      one.close();one=new AutomaticPrintLedger(context,db);states(one,"A","SENT","SENT","SENT");
      CountDownLatch again=new CountDownLatch(1);AtomicReference<AutomaticPrintBatchExecutor.Result> retry=new AtomicReference<>();
      new AutomaticPrintBatchExecutor(one,repo,connections(false,false,false),auth,bWorker,timer)
          .execute("backend",order("A"),"15",r->{retry.set(r);again.countDown();});
      assertTrue(again.await(5,TimeUnit.SECONDS));assertEquals(AutomaticPrintBatchExecutor.Status.DUPLICATE,retry.get().status);
      assertEquals(0,bOpen.get());assertEquals(0,bSends.get());assertEquals(1,count(one,"batches",null));assertEquals(3,count(one,"copies",null));
    }
    if(!same){assertEquals(3,bResult.get().sentCopies);assertEquals(1,count(one,"batches","B"));assertEquals(3,count(one,"copies","B"));states(one,"B","SENT","SENT","SENT");assertFalse(java.util.Arrays.equals(bPayload.get(0),bPayload.get(1)));assertArrayEquals(bPayload.get(1),bPayload.get(2));}
  }
  @Test public void sameOrderConcurrentExecutorsSuppressDuplicate()throws Exception{concurrent(true);}
  @Test public void distinctOrdersRemainContiguous()throws Exception{concurrent(false);}
  @Test public void completedBatchRemainsDuplicateAfterReopen()throws Exception{
    startA("A",false,false);assertTrue(aDone.await(5,TimeUnit.SECONDS));
    assertEquals(3,aSends.get());aWorker.shutdown();assertTrue(aWorker.awaitTermination(5,TimeUnit.SECONDS));one.close();one=new AutomaticPrintLedger(context,db);states(one,"A","SENT","SENT","SENT");
    assertEquals(1,count(one,"batches",null));assertEquals(3,count(one,"copies",null));startB("A");assertTrue(done.await(5,TimeUnit.SECONDS));
    assertEquals(AutomaticPrintBatchExecutor.Status.DUPLICATE,bResult.get().status);assertEquals(0,bOpen.get());assertEquals(0,bSends.get());assertEquals(3,closed.get());
  }
  @Test public void uncertainSecondCopyStaysBlockedAfterReopen()throws Exception{
    startA("A",false,true);assertTrue(aDone.await(5,TimeUnit.SECONDS));
    assertNotNull(aResult.get());assertEquals(AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN,aResult.get().status);assertEquals(2,aSends.get());assertEquals(Arrays.asList("A1","A2"),events);assertEquals(2,closed.get());
    aWorker.shutdown();assertTrue(aWorker.awaitTermination(5,TimeUnit.SECONDS));one.close();one=new AutomaticPrintLedger(context,db);states(one,"A","SENT","OUTCOME_UNKNOWN","QUEUED");assertEquals(1,count(one,"batches",null));assertEquals(3,count(one,"copies",null));
    startB("A");assertTrue(done.await(5,TimeUnit.SECONDS));assertEquals(AutomaticPrintBatchExecutor.Status.DUPLICATE,bResult.get().status);assertEquals(0,bOpen.get());assertEquals(0,bSends.get());states(one,"A","SENT","OUTCOME_UNKNOWN","QUEUED");
  }
}
