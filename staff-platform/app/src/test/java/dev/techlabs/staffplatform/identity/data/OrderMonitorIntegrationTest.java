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
    volatile boolean offline,writeFails;AtomicInteger writes=new AtomicInteger();
    volatile CountDownLatch entered, release;
    public List<Order> load()throws IOException{if(offline)throw new IOException("offline");return rows;}
    public Order detail(String id){return rows.get(0);}
    public void mutate(OrderDraft draft,long principal)throws IOException{
      writes.incrementAndGet();
      if(entered!=null)entered.countDown();
      if(release!=null)try { release.await(4,TimeUnit.SECONDS); }
      catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
      if(writeFails)throw new ApiFailure(0,"Uncertain");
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
}
