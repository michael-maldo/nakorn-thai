package dev.techlabs.staffplatform.printing;

import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.ordering.printing.AutomaticPrintBatchExecutor;
import dev.techlabs.staffplatform.printing.auth.PrinterAuthorization;
import dev.techlabs.staffplatform.printing.connection.*;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import static org.junit.Assert.*;

public class BatchInterruptionTest {
  static class Auth implements PrinterAuthorization {
    volatile String key="A"; final List<Runnable> listeners=new CopyOnWriteArrayList<>();
    public String sessionKey(Operation o){return key;}
    public AutoCloseable observe(Runnable r){listeners.add(r);return ()->listeners.remove(r);}
    void change(String value){key=value;for(Runnable r:listeners)r.run();}
  }
  static class Journal implements AutomaticPrintBatchExecutor.Journal {
    boolean registered;String[] state={null,"QUEUED","QUEUED","QUEUED"};
    public boolean register(String b,String o,String d,long n){if(registered)return false;return registered=true;}
    public int claimNext(String b,String o,long n){for(int i=1;i<=3;i++){if("SENT".equals(state[i]))continue;if(!"QUEUED".equals(state[i]))return 0;state[i]="IN_PROGRESS";return i;}return 0;}
    public boolean finish(String b,String o,int c,String s,long n){state[c]=s;return true;}
  }
  Auth auth;Journal journal;PrinterProfile profile;PrinterConfigurationRepository repo;ScheduledExecutorService timer;
  @Before public void setUp(){auth=new Auth();journal=new Journal();profile=new PrinterProfile();profile.name="Synthetic";profile.endpoint="printer.test";profile.driver="escpos";profile.compatibilityConfirmed=true;
    repo=new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store(){public String read(){return "{\"schemaVersion\":1,\"profiles\":"+new Gson().toJson(Collections.singletonList(profile))+"}";}public boolean write(String s){return true;}},auth);
    timer=Executors.newSingleThreadScheduledExecutor();}
  @After public void tearDown(){timer.shutdownNow();Thread.interrupted();}
  Order order(){return new Order("id","123","NEW",1,"PAY_AT_RESTAURANT",null,Collections.emptyList());}
  AutomaticPrintBatchExecutor batch(Executor worker,PrinterConnectionManager c){return new AutomaticPrintBatchExecutor(journal,repo,c,auth,worker,timer,AutomaticPrintBatchExecutor::formatCopy);}
  void awaitQueued(Thread t){long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!PrinterJobSerializer.process().isQueued(t)&&System.nanoTime()<end)Thread.yield();assertTrue(PrinterJobSerializer.process().isQueued(t));}
  void followup(){
    String[] before=journal.state.clone();Thread.interrupted();auth.change("B");Journal next=new Journal();
    AtomicInteger sends=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    ExecutorService worker=Executors.newSingleThreadExecutor();CountDownLatch done=new CountDownLatch(1);
    try {
      new AutomaticPrintBatchExecutor(next,repo,p->new PrinterConnection(){public void send(byte[] b){sends.incrementAndGet();}public void close(){}},auth,worker,timer,AutomaticPrintBatchExecutor::formatCopy)
        .execute("backend",new Order("new-id","456","NEW",1,"PAY_AT_RESTAURANT",null,Collections.emptyList()),"15",r->{result.set(r);callbacks.incrementAndGet();done.countDown();});
      assertTrue(done.await(3,TimeUnit.SECONDS));assertEquals(3,sends.get());assertEquals(1,callbacks.get());assertEquals(AutomaticPrintBatchExecutor.Status.SENT,result.get().status);
      for(int i=1;i<=3;i++)assertEquals("SENT",next.state[i]);assertArrayEquals(before,journal.state);
    } catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
    finally{worker.shutdownNow();}
  }
  @Test public void detectedSessionCannotBeReboundToReplacement(){
    AtomicInteger opens=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    auth.change("B");batch(Runnable::run,p->{opens.incrementAndGet();return null;})
      .executeForSession("backend",order(),"15","A",result::set);
    assertEquals(0,opens.get());assertFalse(journal.registered);assertEquals(AutomaticPrintBatchExecutor.FailureReason.AUTHORIZATION,result.get().failureReason);
  }
  @Test public void interruptedWhileWaitingOpensNothingAndRestoresInterrupt()throws Exception{
    AtomicReference<Thread> thread=new AtomicReference<>();AtomicBoolean interrupted=new AtomicBoolean();AtomicInteger callbacks=new AtomicInteger(),opens=new AtomicInteger();CountDownLatch done=new CountDownLatch(1),started=new CountDownLatch(1);
    ExecutorService pool=Executors.newSingleThreadExecutor();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    try(PrinterJobSerializer.Ownership lock=PrinterJobSerializer.process().acquire(profile)){
      batch(command->pool.execute(()->{thread.set(Thread.currentThread());started.countDown();command.run();interrupted.set(Thread.currentThread().isInterrupted());}),p->{opens.incrementAndGet();return null;})
          .execute("backend",order(),"15",r->{result.set(r);callbacks.incrementAndGet();done.countDown();});
      assertTrue(started.await(2,TimeUnit.SECONDS));awaitQueued(thread.get());thread.get().interrupt();assertTrue(done.await(3,TimeUnit.SECONDS));
      assertEquals(0,opens.get());assertEquals(1,callbacks.get());assertFalse(journal.registered);assertEquals(AutomaticPrintBatchExecutor.Status.FAILED_BEFORE_SEND,result.get().status);
    } finally {pool.shutdown();assertTrue(pool.awaitTermination(3,TimeUnit.SECONDS));}
    assertTrue(interrupted.get());assertEquals(AutomaticPrintBatchExecutor.FailureReason.INTERRUPTED,result.get().failureReason);followup();
  }
  @Test public void interruptAfterOpenBeforeSendIsSafelyUnsent(){
    AtomicInteger closes=new AtomicInteger(),sends=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    batch(Runnable::run,p->{Thread.currentThread().interrupt();return new PrinterConnection(){public void send(byte[] b){sends.incrementAndGet();}public void close(){closes.incrementAndGet();}};})
      .execute("backend",order(),"15",r->{result.set(r);callbacks.incrementAndGet();});
    assertEquals(0,sends.get());assertEquals(1,closes.get());assertEquals(1,callbacks.get());assertEquals("FAILED_BEFORE_SEND",journal.state[1]);assertEquals("QUEUED",journal.state[2]);assertTrue(Thread.currentThread().isInterrupted());assertEquals(AutomaticPrintBatchExecutor.Status.FAILED_BEFORE_SEND,result.get().status);assertEquals(AutomaticPrintBatchExecutor.FailureReason.INTERRUPTED,result.get().failureReason);followup();
  }
  @Test public void interruptDuringSecondSendIsUncertainAndCloses(){
    AtomicInteger opens=new AtomicInteger(),sends=new AtomicInteger(),closes=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    batch(Runnable::run,p->{opens.incrementAndGet();return new PrinterConnection(){public void send(byte[] b)throws IOException{if(sends.incrementAndGet()==2){Thread.currentThread().interrupt();throw new IOException("interrupted in send");}}public void close(){closes.incrementAndGet();}};})
      .execute("backend",order(),"15",r->{result.set(r);callbacks.incrementAndGet();});
    assertEquals(2,sends.get());assertEquals(2,opens.get());assertEquals(2,closes.get());assertEquals(1,callbacks.get());assertEquals("SENT",journal.state[1]);assertEquals("OUTCOME_UNKNOWN",journal.state[2]);assertEquals("QUEUED",journal.state[3]);assertEquals(AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN,result.get().status);assertEquals(1,result.get().sentCopies);assertTrue(Thread.currentThread().isInterrupted());assertEquals(AutomaticPrintBatchExecutor.FailureReason.INTERRUPTED,result.get().failureReason);followup();
  }
  @Test public void rejectedWorkerNeverRegistersOrOpens(){AtomicInteger opens=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    batch(task->{throw new RejectedExecutionException();},p->{opens.incrementAndGet();return null;}).execute("backend",order(),"15",r->{result.set(r);callbacks.incrementAndGet();});
    assertEquals(1,callbacks.get());assertEquals(0,opens.get());assertFalse(journal.registered);assertEquals(AutomaticPrintBatchExecutor.Status.FAILED_BEFORE_SEND,result.get().status);assertEquals(AutomaticPrintBatchExecutor.FailureReason.SUBMISSION_REJECTED,result.get().failureReason);followup();
  }
  @Test public void revocationDuringSecondSendClosesAndLeavesUncertain()throws Exception{
    ExecutorService pool=Executors.newSingleThreadExecutor();CountDownLatch second=new CountDownLatch(1),closedSignal=new CountDownLatch(1),done=new CountDownLatch(1);
    AtomicInteger sends=new AtomicInteger(),closes=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    try {
      batch(pool,p->new PrinterConnection(){public void send(byte[] b)throws IOException{
        if(sends.incrementAndGet()==2){second.countDown();try{if(!closedSignal.await(3,TimeUnit.SECONDS))throw new IOException("timeout");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}throw new IOException("closed during send");}}
        public void close(){if(closes.incrementAndGet()==2)closedSignal.countDown();}})
        .execute("backend",order(),"15",r->{result.set(r);callbacks.incrementAndGet();done.countDown();});
      assertTrue(second.await(3,TimeUnit.SECONDS));auth.change(null);assertTrue(done.await(3,TimeUnit.SECONDS));
      assertEquals(2,sends.get());assertEquals(2,closes.get());assertEquals(1,callbacks.get());assertEquals("SENT",journal.state[1]);
      assertEquals("OUTCOME_UNKNOWN",journal.state[2]);assertEquals("QUEUED",journal.state[3]);assertEquals(AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN,result.get().status);
    } finally {closedSignal.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(3,TimeUnit.SECONDS));}
    followup();
  }
  @Test public void revokedWhileQueuedDoesNotOpenOrRegister()throws Exception{
    ExecutorService pool=Executors.newSingleThreadExecutor();CountDownLatch started=new CountDownLatch(1),done=new CountDownLatch(1);
    AtomicReference<Thread> worker=new AtomicReference<>();AtomicInteger opens=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    try(PrinterJobSerializer.Ownership lock=PrinterJobSerializer.process().acquire(profile)){
      batch(task->pool.execute(()->{worker.set(Thread.currentThread());started.countDown();task.run();}),p->{opens.incrementAndGet();return null;})
        .execute("backend",order(),"15",r->{result.set(r);callbacks.incrementAndGet();done.countDown();});
      assertTrue(started.await(2,TimeUnit.SECONDS));awaitQueued(worker.get());auth.change(null);
    }
    try{assertTrue(done.await(3,TimeUnit.SECONDS));assertEquals(0,opens.get());assertEquals(1,callbacks.get());assertFalse(journal.registered);assertEquals(AutomaticPrintBatchExecutor.Status.FAILED_BEFORE_SEND,result.get().status);assertEquals(AutomaticPrintBatchExecutor.FailureReason.AUTHORIZATION,result.get().failureReason);}
    finally{pool.shutdownNow();assertTrue(pool.awaitTermination(3,TimeUnit.SECONDS));}
    followup();
  }

  @Test public void interruptedWhileOpeningConnectionIsSafelyUnsent()throws Exception{
    ExecutorService worker=Executors.newSingleThreadExecutor();CountDownLatch opening=new CountDownLatch(1),done=new CountDownLatch(1);AtomicReference<Thread> thread=new AtomicReference<>();
    AtomicInteger callbacks=new AtomicInteger(),sends=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    try {
      batch(worker,p->{thread.set(Thread.currentThread());opening.countDown();try{new CountDownLatch(1).await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}return new PrinterConnection(){public void send(byte[] b){sends.incrementAndGet();}public void close(){}};})
        .execute("backend",order(),"15",r->{result.set(r);callbacks.incrementAndGet();done.countDown();});
      assertTrue(opening.await(3,TimeUnit.SECONDS));thread.get().interrupt();assertTrue(done.await(3,TimeUnit.SECONDS));
      assertEquals(0,sends.get());assertEquals(1,callbacks.get());assertEquals("FAILED_BEFORE_SEND",journal.state[1]);assertEquals("QUEUED",journal.state[2]);
      assertEquals(AutomaticPrintBatchExecutor.FailureReason.INTERRUPTED,result.get().failureReason);
    } finally{worker.shutdownNow();assertTrue(worker.awaitTermination(3,TimeUnit.SECONDS));}
    followup();
  }

  @Test public void sessionReplacementWhileWaitingRejectsOldLeaseThenAllowsNewBatch()throws Exception{
    ExecutorService pool=Executors.newSingleThreadExecutor();CountDownLatch started=new CountDownLatch(1),done=new CountDownLatch(1);
    AtomicReference<Thread> worker=new AtomicReference<>();AtomicInteger opens=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    try(PrinterJobSerializer.Ownership lock=PrinterJobSerializer.process().acquire(profile)){
      batch(task->pool.execute(()->{worker.set(Thread.currentThread());started.countDown();task.run();}),p->{opens.incrementAndGet();return null;})
        .execute("backend",order(),"15",r->{result.set(r);done.countDown();});
      assertTrue(started.await(2,TimeUnit.SECONDS));awaitQueued(worker.get());auth.change("B");
    }
    try{assertTrue(done.await(3,TimeUnit.SECONDS));assertEquals(0,opens.get());assertFalse(journal.registered);assertEquals(AutomaticPrintBatchExecutor.FailureReason.AUTHORIZATION,result.get().failureReason);}
    finally{pool.shutdownNow();assertTrue(pool.awaitTermination(3,TimeUnit.SECONDS));}
    followup();
  }
  @Test public void revocationBetweenCopiesAllowsIndependentFollowup(){
    for(int stop=1;stop<=2;stop++){
      auth.change("A");journal=new Journal();final int limit=stop;AtomicInteger sends=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
      batch(Runnable::run,p->new PrinterConnection(){public void send(byte[] b){if(sends.incrementAndGet()==limit)auth.change(null);}public void close(){}})
        .execute("backend",order(),"15",result::set);
      assertEquals(limit,sends.get());assertEquals(AutomaticPrintBatchExecutor.Status.PARTIAL,result.get().status);assertEquals(AutomaticPrintBatchExecutor.FailureReason.AUTHORIZATION,result.get().failureReason);
      assertEquals("QUEUED",journal.state[limit+1]);followup();
    }
  }

}
