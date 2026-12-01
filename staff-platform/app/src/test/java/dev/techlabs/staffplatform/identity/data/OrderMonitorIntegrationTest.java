package dev.techlabs.staffplatform.identity.data;

import dev.techlabs.staffplatform.ordering.data.*;
import dev.techlabs.staffplatform.ordering.model.*;
import dev.techlabs.staffplatform.ordering.monitoring.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import static org.junit.Assert.*;

public class OrderMonitorIntegrationTest {
  FakeAuthBackend auth;SessionManager sessions;ScheduledExecutorService timer;OrderSession identity;OrderMonitor monitor;Repo repo;
  static Order order(String id,String status,long version){return new Order(id,id,status,version,"PAY_AT_RESTAURANT",null,Collections.emptyList());}
  static final class Repo implements OrderRepository{
    volatile List<Order> rows=Collections.singletonList(order("a","NEW",1));
    volatile boolean offline,writeFails,reflectWrite;AtomicInteger writes=new AtomicInteger();
    volatile CountDownLatch entered, release;
    public List<Order> load()throws IOException{if(offline)throw new IOException("offline");return rows;}
    public Order detail(String id)throws IOException{for(Order order:rows)if(id.equals(order.id))return order;throw new IOException("missing order");}
    public void mutate(OrderDraft draft,long principal)throws IOException{
      writes.incrementAndGet();
      if(entered!=null)entered.countDown();
      if(release!=null)try { release.await(4,TimeUnit.SECONDS); }
      catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
      if(writeFails)throw new ApiFailure(0,"Uncertain");
      if(reflectWrite){List<Order> updated=new ArrayList<>();for(Order value:rows)updated.add(value.id.equals(draft.orderId)?new Order(value.id,value.reference,draft.operation,value.version+1,value.paymentMethod,value.paidAt,value.items):value);rows=updated;}
    }
  }
  void await(java.util.function.BooleanSupplier c)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);while(!c.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);assertTrue(c.getAsBoolean());}
  @Before public void setup()throws Exception{
    auth=new FakeAuthBackend();sessions=new SessionManager(()->auth,new FakeAuthBackend.Flags());sessions.start();await(()->!sessions.state().busy);
    sessions.login("test-admin","test-password");await(()->!sessions.state().busy);timer=Executors.newSingleThreadScheduledExecutor();
    identity=new OrderSession(sessions);repo=new Repo();monitor=new OrderMonitor(timer,repo,identity);monitor.sessionChanged();monitor.setForeground(true);
    await(()->monitor.snapshot().canWrite());
  }
  @After public void close(){monitor.setForeground(false);timer.shutdownNow();sessions.close();}
  @Test public void firstSnapshotSilentNewOrderAlertsOnceAndAcknowledges()throws Exception{
    assertEquals(0,monitor.snapshot().alertSequence);repo.rows=Arrays.asList(order("a","NEW",1),order("b","NEW",1));
    monitor.refresh();await(()->monitor.snapshot().unacknowledged==1);assertEquals(1,monitor.snapshot().alertSequence);
    monitor.refresh();await(()->monitor.snapshot().canWrite());assertEquals(1,monitor.snapshot().alertSequence);
    monitor.acknowledge();assertEquals(0,monitor.snapshot().unacknowledged);
  }
  @Test public void ambiguousWriteBlocksDuplicateUntilSuccessfulReconciliation()throws Exception{
    repo.writeFails=true;repo.offline=true;OrderDraft draft=new OrderDraft(monitor.snapshot().find("a"),"ACCEPTED");AtomicBoolean done=new AtomicBoolean();
    assertTrue(monitor.mutate(draft,success->done.set(true)));assertFalse(monitor.mutate(draft,success->fail()));
    await(done::get);await(()->monitor.snapshot().error!=null);assertEquals(1,repo.writes.get());assertTrue(monitor.snapshot().blocked);assertTrue(draft.invalidated);
    repo.offline=false;repo.rows=Collections.singletonList(order("a","ACCEPTED",2));monitor.refresh();await(()->monitor.snapshot().canWrite());
    assertEquals("ACCEPTED",monitor.snapshot().find("a").status);assertFalse(monitor.mutate(draft,success->fail()));
  }
  @Test public void logoutDuringMutationRejectsStaleCompletion()throws Exception{
    repo.entered=new CountDownLatch(1);repo.release=new CountDownLatch(1);
    OrderDraft draft=new OrderDraft(monitor.snapshot().find("a"),"ACCEPTED");
    AtomicBoolean completed=new AtomicBoolean(),success=new AtomicBoolean(true);
    assertTrue(monitor.mutate(draft,ok->{success.set(ok);completed.set(true);}));
    assertTrue(repo.entered.await(4,TimeUnit.SECONDS));
    sessions.logout();monitor.sessionChanged();repo.release.countDown();
    await(completed::get);
    assertFalse(success.get());assertTrue(monitor.snapshot().orders.isEmpty());
    assertFalse(monitor.snapshot().canWrite());assertEquals(1,repo.writes.get());
  }
  @Test public void foregroundResumeRequiresRefreshAndLogoutClearsQueue()throws Exception{
    monitor.setForeground(false);assertFalse(monitor.snapshot().canWrite());monitor.setForeground(true);await(()->monitor.snapshot().canWrite());
    sessions.logout();monitor.sessionChanged();assertTrue(monitor.snapshot().orders.isEmpty());assertFalse(monitor.snapshot().canWrite());
  }
  @Test public void monitorSnapshotsDriveThreeCopiesWithoutChangingOrderOrAlert()throws Exception{
    androidx.arch.core.executor.ArchTaskExecutor.getInstance().setDelegate(new androidx.arch.core.executor.TaskExecutor(){public void executeOnDiskIO(Runnable r){r.run();}public void postToMainThread(Runnable r){r.run();}public boolean isMainThread(){return true;}});
    ExecutorService printerWorker=Executors.newSingleThreadExecutor();ScheduledExecutorService printTimer=Executors.newSingleThreadScheduledExecutor();
    CountDownLatch releasePrinter=new CountDownLatch(1),workerHeld=new CountDownLatch(1);
    printerWorker.execute(()->{workerHeld.countDown();try{releasePrinter.await(4,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});
    try{
      assertTrue(workerHeld.await(2,TimeUnit.SECONDS));
      dev.techlabs.staffplatform.printing.model.PrinterProfile p=new dev.techlabs.staffplatform.printing.model.PrinterProfile();p.name="test";p.endpoint="printer.test";p.driver="escpos";p.compatibilityConfirmed=true;
      dev.techlabs.staffplatform.printing.auth.PrinterAuthorization pa=new dev.techlabs.staffplatform.printing.auth.PrinterAuthorization(){public String sessionKey(Operation op){return sessions.adminSessionKey();}public AutoCloseable observe(Runnable r){return sessions.observe(r);}};
      dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository profiles=new dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository(new dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository.Store(){public String read(){return "{\"schemaVersion\":1,\"profiles\":"+new com.google.gson.Gson().toJson(Collections.singletonList(p))+"}";}public boolean write(String s){return true;}},pa);
      class J implements dev.techlabs.staffplatform.ordering.printing.AutomaticPrintBatchExecutor.Journal{final Map<String,Integer> copies=new HashMap<>();public synchronized boolean register(String b,String id,String d,long t){if(copies.containsKey(id))return false;copies.put(id,0);return true;}public synchronized int claimNext(String b,String id,long t){int n=copies.get(id)+1;copies.put(id,n);return n;}public boolean finish(String b,String id,int c,String st,long t){return true;}}
      List<byte[]> sends=Collections.synchronizedList(new ArrayList<>());CountDownLatch printed=new CountDownLatch(3);AtomicInteger attempts=new AtomicInteger(),failAt=new AtomicInteger(-1);
      dev.techlabs.staffplatform.ordering.printing.AutomaticPrintBatchExecutor batch=new dev.techlabs.staffplatform.ordering.printing.AutomaticPrintBatchExecutor(new J(),profiles,q->new dev.techlabs.staffplatform.printing.connection.PrinterConnection(){public void send(byte[] bytes)throws IOException{if(attempts.incrementAndGet()==failAt.get())throw new IOException("synthetic partial send");sends.add(bytes.clone());printed.countDown();}public void close(){}},pa,printerWorker,printTimer,dev.techlabs.staffplatform.ordering.printing.AutomaticPrintBatchExecutor::formatCopy);
      dev.techlabs.staffplatform.ordering.printing.AutomaticPrintCoordinator coordinator=new dev.techlabs.staffplatform.ordering.printing.AutomaticPrintCoordinator("https://example.invalid/",identity,batch,null,null,(id,session)->"cancelled-before-send".equals(id) ? order(id,"CANCELLED",2) : repo.detail(id));
      Order.Line line=new Order.Line();line.dishName="synthetic";line.quantity=1;line.selectedOptions=Collections.emptyList();
      Order existing = new Order("a","a","NEW",1,"PAY_AT_RESTAURANT",null,Collections.singletonList(line));
      repo.rows = Collections.singletonList(existing);
      monitor.setIncomingListener(coordinator::accept);
      monitor.refresh();
      await(() -> monitor.snapshot().canWrite());
      coordinator.accept(repo.rows,identity.generation());
      assertEquals(0,sends.size());
      Order next=new Order("b","b","NEW",1,"PAY_AT_RESTAURANT",null,Collections.singletonList(line));repo.rows=Arrays.asList(order("a","NEW",1),next);
      monitor.refresh();await(()->monitor.snapshot().unacknowledged==1);assertEquals(1,monitor.snapshot().alertSequence);assertEquals("NEW",monitor.snapshot().find("b").status);assertEquals(0,repo.writes.get());
      AtomicInteger acceptancePrints=new AtomicInteger();
      dev.techlabs.staffplatform.ordering.ui.OrdersViewModel vm=new dev.techlabs.staffplatform.ordering.ui.OrdersViewModel(monitor,identity,(o,m,callback)->{acceptancePrints.incrementAndGet();return true;});
      repo.reflectWrite=true;OrderAction accept=vm.action("b","ACCEPTED","synthetic-accept");assertNotNull(accept);assertTrue(vm.submit(accept));
      await(()->repo.writes.get()==1);await(()->accept.finished);assertEquals("ACCEPTED",repo.detail("b").status);assertEquals(0,acceptancePrints.get());assertEquals(0,sends.size());
      releasePrinter.countDown();assertTrue(printed.await(4,TimeUnit.SECONDS));assertEquals(3,sends.size());assertFalse(Arrays.equals(sends.get(0),sends.get(1)));assertArrayEquals(sends.get(1),sends.get(2));
      monitor.refresh();await(()->monitor.snapshot().canWrite());assertEquals(3,sends.size());
      assertTrue(vm.reprint("b"));
      assertEquals(1, acceptancePrints.get());
      Order third = new com.google.gson.Gson().fromJson(
          "{\"id\":\"c\",\"reference\":\"c\",\"status\":\"NEW\",\"version\":1,"
              + "\"paymentMethod\":\"PAY_AT_RESTAURANT\",\"items\":[],"
              + "\"comboLines\":[{\"quantity\":1,\"name\":\"Synthetic Combo\"}]}", Order.class);
      Order fourth=new Order("d","d","NEW",1,"PAY_AT_RESTAURANT",null,Collections.singletonList(line));
      repo.rows=Arrays.asList(order("a","NEW",1),next,third,fourth,order("historical","ACCEPTED",1));monitor.refresh();
      await(()->sends.size()==9);assertFalse(Arrays.equals(sends.get(3),sends.get(4)));assertArrayEquals(sends.get(4),sends.get(5));assertFalse(Arrays.equals(sends.get(6),sends.get(7)));assertArrayEquals(sends.get(7),sends.get(8));assertFalse(Arrays.equals(sends.get(3),sends.get(6)));
      assertEquals("NEW", repo.detail("c").status);
      assertEquals(1, repo.writes.get());
      assertTrue(new String(sends.get(3), java.nio.charset.StandardCharsets.US_ASCII).contains("Synthetic Combo"));
      repo.offline=true;monitor.refresh();await(()->monitor.snapshot().error!=null);repo.offline=false;monitor.refresh();await(()->monitor.snapshot().error==null);assertEquals(9,sends.size());
      Order pending=new Order("pending","pending","NEW",1,"PAYPAL",null,Collections.singletonList(line));
      repo.rows=Arrays.asList(order("a","NEW",1),next,third,fourth,pending);monitor.refresh();await(()->monitor.snapshot().find("pending")!=null);assertEquals(9,sends.size());
      Order paid=new Order("pending","pending","NEW",2,"PAYPAL","2026-01-01T00:00:00Z",Collections.singletonList(line));
      repo.rows=Arrays.asList(order("a","NEW",1),next,third,fourth,paid);monitor.refresh();await(()->sends.size()==12);
      p.enabled=false;Order failed=new Order("failed","failed","NEW",1,"PAY_AT_RESTAURANT",null,Collections.singletonList(line));
      repo.rows=Arrays.asList(order("a","NEW",1),next,third,fourth,paid,failed);monitor.refresh();await(()->coordinator.results().containsKey("failed"));
      assertEquals(dev.techlabs.staffplatform.ordering.printing.AutomaticPrintBatchExecutor.Status.FAILED_BEFORE_SEND,coordinator.results().get("failed").status);assertEquals(12,sends.size());
      p.enabled=true;Order later=new Order("later","later","NEW",1,"PAY_AT_RESTAURANT",null,Collections.singletonList(line));
      repo.rows=Arrays.asList(order("a","NEW",1),next,third,fourth,paid,failed,later);monitor.refresh();await(()->sends.size()==15);assertTrue(coordinator.status.getValue().contains("review required"));
      failAt.set(17);Order uncertain=new Order("uncertain","uncertain","NEW",1,"PAY_AT_RESTAURANT",null,Collections.singletonList(line));
      repo.rows=Arrays.asList(order("a","NEW",1),next,third,fourth,paid,failed,later,uncertain);monitor.refresh();await(()->coordinator.results().containsKey("uncertain"));
      assertEquals(dev.techlabs.staffplatform.ordering.printing.AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN,coordinator.results().get("uncertain").status);assertEquals(1,coordinator.results().get("uncertain").sentCopies);assertEquals(16,sends.size());
      Order cancelled = new Order("cancelled-before-send","cancelled-before-send","NEW",1,
          "PAY_AT_RESTAURANT",null,Collections.singletonList(line));
      repo.rows=Arrays.asList(next,third,fourth,paid,failed,later,uncertain,cancelled);
      monitor.refresh();
      await(() -> coordinator.results().containsKey(cancelled.id));
      assertEquals(dev.techlabs.staffplatform.ordering.printing.AutomaticPrintBatchExecutor.Status.FAILED_BEFORE_SEND,
          coordinator.results().get(cancelled.id).status);
      assertEquals(16,sends.size());
      assertEquals(1,repo.writes.get());
    }finally{releasePrinter.countDown();printerWorker.shutdownNow();printTimer.shutdownNow();monitor.setIncomingListener((rows,generation)->{});monitor.setListener(state->{});androidx.arch.core.executor.ArchTaskExecutor.getInstance().setDelegate(null);}
  }

}
