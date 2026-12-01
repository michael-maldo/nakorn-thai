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

/** Manually controlled scheduler; no network, wall-clock timeout or physical printer. */
public class BatchDeadlineTest {
  static class Task implements ScheduledFuture<Object> {
    final Runnable action;volatile boolean cancelled;Task(Runnable r){action=r;}
    public boolean cancel(boolean interrupt){cancelled=true;return true;}public boolean isCancelled(){return cancelled;}
    public boolean isDone(){return cancelled;}public Object get(){return null;}public Object get(long t,TimeUnit u){return null;}
    public long getDelay(TimeUnit unit){return 0;}public int compareTo(Delayed d){return 0;}
    void fire(){if(!cancelled)action.run();} void alreadyStarted(){action.run();}
  }
  static class Timer extends ScheduledThreadPoolExecutor {
    final List<Task> tasks=new CopyOnWriteArrayList<>();boolean reject;
    Timer(){super(1);}
    @Override public ScheduledFuture<?> schedule(Runnable r,long delay,TimeUnit unit){
      assertEquals(8000,unit.toMillis(delay));if(reject)throw new RejectedExecutionException("synthetic");Task task=new Task(r);tasks.add(task);return task;
    }
  }
  static class Auth implements PrinterAuthorization {public String sessionKey(Operation o){return "admin";}public AutoCloseable observe(Runnable r){return ()->{};}}
  static class Journal implements AutomaticPrintBatchExecutor.Journal {
    boolean registered;String[] state={null,"QUEUED","QUEUED","QUEUED"};
    public boolean register(String b,String o,String d,long n){if(registered)return false;return registered=true;}
    public int claimNext(String b,String o,long n){for(int i=1;i<=3;i++){if("SENT".equals(state[i]))continue;if(!"QUEUED".equals(state[i]))return 0;state[i]="IN_PROGRESS";return i;}return 0;}
    public boolean finish(String b,String o,int c,String s,long n){state[c]=s;return true;}
  }
  Timer timer;Auth auth;Journal journal;PrinterProfile profile;PrinterConfigurationRepository repo;
  @Before public void setUp(){timer=new Timer();auth=new Auth();journal=new Journal();profile=new PrinterProfile();profile.name="test";profile.endpoint="printer.test";profile.driver="escpos";profile.compatibilityConfirmed=true;
    repo=new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store(){public String read(){return "{\"schemaVersion\":1,\"profiles\":"+new Gson().toJson(Collections.singletonList(profile))+"}";}public boolean write(String v){return true;}},auth);}
  @After public void tearDown(){timer.shutdownNow();}
  Order order(String id){return new Order(id,id,"NEW",1,"PAY_AT_RESTAURANT",null,Collections.emptyList());}
  AutomaticPrintBatchExecutor batch(Journal j,Executor e,PrinterConnectionManager c){return new AutomaticPrintBatchExecutor(j,repo,c,auth,e,timer,AutomaticPrintBatchExecutor::formatCopy);}
  @Test public void successCancelsEveryDeadlineAndStaleCallbackCannotCloseLaterConnection(){
    AtomicInteger closes=new AtomicInteger(),callbacks=new AtomicInteger();List<byte[]> payloads=new ArrayList<>();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    batch(journal,Runnable::run,p->new PrinterConnection(){public void send(byte[] bytes){payloads.add(bytes.clone());}public void close(){closes.incrementAndGet();}})
      .execute("backend",order("A"),"15",r->{result.set(r);callbacks.incrementAndGet();});
    assertEquals(3,payloads.size());assertFalse(Arrays.equals(payloads.get(0),payloads.get(1)));assertArrayEquals(payloads.get(1),payloads.get(2));assertEquals(3,closes.get());assertEquals(1,callbacks.get());
    assertEquals(3,timer.tasks.size());for(Task t:timer.tasks){assertTrue(t.cancelled);t.fire();}assertEquals(3,closes.get());
    // Simulate a callback that already began before cancellation. Guarded connections are per-copy and idempotent.
    timer.tasks.get(0).alreadyStarted();assertEquals(3,closes.get());
    for(int i=1;i<=3;i++)assertEquals("SENT",journal.state[i]);assertEquals(AutomaticPrintBatchExecutor.Status.SENT,result.get().status);
  }
  @Test public void expiryOnCopyTwoStopsBatchAndAllowsIndependentFollowup()throws Exception{
    ExecutorService worker=Executors.newSingleThreadExecutor();CountDownLatch blocked=new CountDownLatch(1),closed=new CountDownLatch(1),done=new CountDownLatch(1);
    AtomicInteger sends=new AtomicInteger(),closes=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    try{
      batch(journal,worker,p->new PrinterConnection(){final int id=sends.get()+1;public void send(byte[] b)throws IOException{
        if(sends.incrementAndGet()==2){blocked.countDown();try{if(!closed.await(3,TimeUnit.SECONDS))throw new IOException("timeout");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}throw new IOException("closed during send");}}
        public void close(){closes.incrementAndGet();if(id==2)closed.countDown();}})
        .execute("backend",order("A"),"15",r->{result.set(r);callbacks.incrementAndGet();done.countDown();});
      assertTrue(blocked.await(3,TimeUnit.SECONDS));assertEquals(2,timer.tasks.size());timer.tasks.get(1).fire();assertTrue(done.await(3,TimeUnit.SECONDS));
      assertEquals(2,sends.get());assertEquals(2,closes.get());assertEquals(1,callbacks.get());assertEquals("SENT",journal.state[1]);assertEquals("OUTCOME_UNKNOWN",journal.state[2]);assertEquals("QUEUED",journal.state[3]);
      assertEquals(AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN,result.get().status);assertTrue(timer.tasks.get(1).cancelled);
      AtomicInteger followup=new AtomicInteger();Journal next=new Journal();batch(next,Runnable::run,p->new PrinterConnection(){public void send(byte[] b){followup.incrementAndGet();}public void close(){}}).execute("backend",order("B"),"15",r->assertEquals(AutomaticPrintBatchExecutor.Status.SENT,r.status));assertEquals(3,followup.get());
    } finally{closed.countDown();worker.shutdownNow();assertTrue(worker.awaitTermination(3,TimeUnit.SECONDS));}
  }
  @Test public void rejectedDeadlineNeverSendsAndCloses(){
    timer.reject=true;AtomicInteger sends=new AtomicInteger(),closes=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    batch(journal,Runnable::run,p->new PrinterConnection(){public void send(byte[] b){sends.incrementAndGet();}public void close(){closes.incrementAndGet();}}).execute("backend",order("A"),"15",r->{result.set(r);callbacks.incrementAndGet();});
    assertEquals(0,sends.get());assertEquals(1,closes.get());assertEquals(1,callbacks.get());assertEquals("FAILED_BEFORE_SEND",journal.state[1]);assertEquals("QUEUED",journal.state[2]);assertEquals(AutomaticPrintBatchExecutor.Status.FAILED_BEFORE_SEND,result.get().status);assertEquals(AutomaticPrintBatchExecutor.FailureReason.SUBMISSION_REJECTED,result.get().failureReason);
    timer.reject=false;AtomicInteger follow=new AtomicInteger();batch(new Journal(),Runnable::run,p->new PrinterConnection(){public void send(byte[] b){follow.incrementAndGet();}public void close(){}}).execute("backend",order("B"),"15",r->assertEquals(AutomaticPrintBatchExecutor.Status.SENT,r.status));assertEquals(3,follow.get());
  }
  @Test public void closeFailureAfterSuccessfulSendIsConservativelyUnknown(){
    AtomicInteger sends=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    batch(journal,Runnable::run,p->new PrinterConnection(){public void send(byte[] b){sends.incrementAndGet();}public void close()throws IOException{throw new IOException("close failed");}}).execute("backend",order("A"),"15",r->{result.set(r);callbacks.incrementAndGet();});
    assertEquals(1,sends.get());assertEquals(1,callbacks.get());assertEquals("OUTCOME_UNKNOWN",journal.state[1]);assertEquals("QUEUED",journal.state[2]);assertTrue(timer.tasks.get(0).cancelled);assertEquals(AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN,result.get().status);
    AtomicInteger follow=new AtomicInteger();batch(new Journal(),Runnable::run,p->new PrinterConnection(){public void send(byte[] b){follow.incrementAndGet();}public void close(){}}).execute("backend",order("B"),"15",r->assertEquals(AutomaticPrintBatchExecutor.Status.SENT,r.status));assertEquals(3,follow.get());
  }
  @Test public void closeFailureBeforeSendRemainsSafelyUnsent(){
    timer.reject=true;AtomicInteger sends=new AtomicInteger(),closes=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    batch(journal,Runnable::run,p->new PrinterConnection(){public void send(byte[] b){sends.incrementAndGet();}public void close()throws IOException{closes.incrementAndGet();throw new IOException("close failed");}}).execute("backend",order("A"),"15",r->{result.set(r);callbacks.incrementAndGet();});
    assertEquals(0,sends.get());assertEquals(1,closes.get());assertEquals(1,callbacks.get());assertEquals("FAILED_BEFORE_SEND",journal.state[1]);assertEquals("QUEUED",journal.state[2]);assertEquals(AutomaticPrintBatchExecutor.Status.FAILED_BEFORE_SEND,result.get().status);
    timer.reject=false;AtomicInteger follow=new AtomicInteger();batch(new Journal(),Runnable::run,p->new PrinterConnection(){public void send(byte[] b){follow.incrementAndGet();}public void close(){}}).execute("backend",order("B"),"15",r->assertEquals(AutomaticPrintBatchExecutor.Status.SENT,r.status));assertEquals(3,follow.get());
  }
  @Test public void sendAndCloseFailuresStayUncertain(){
    AtomicInteger sends=new AtomicInteger(),closes=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    batch(journal,Runnable::run,p->new PrinterConnection(){public void send(byte[] b)throws IOException{sends.incrementAndGet();throw new IOException("send failed");}public void close()throws IOException{closes.incrementAndGet();throw new IOException("close failed");}}).execute("backend",order("A"),"15",r->{result.set(r);callbacks.incrementAndGet();});
    assertEquals(1,sends.get());assertEquals(1,closes.get());assertEquals(1,callbacks.get());assertEquals("OUTCOME_UNKNOWN",journal.state[1]);assertEquals("QUEUED",journal.state[2]);assertTrue(timer.tasks.get(0).cancelled);assertEquals(AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN,result.get().status);
  }

  @Test public void alreadyStartedOldDeadlineCannotCloseNextConnection(){
    AtomicInteger opened=new AtomicInteger(),closed=new AtomicInteger(),sent=new AtomicInteger(),callbacks=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    batch(journal,Runnable::run,p->{final int id=opened.incrementAndGet();return new PrinterConnection(){public void send(byte[] b){sent.incrementAndGet();if(id==2){assertTrue(timer.tasks.get(0).cancelled);timer.tasks.get(0).alreadyStarted();assertEquals(1,closed.get());}}public void close(){closed.incrementAndGet();}};})
      .execute("backend",order("A"),"15",r->{result.set(r);callbacks.incrementAndGet();});
    assertEquals(3,opened.get());assertEquals(3,sent.get());assertEquals(3,closed.get());assertEquals(1,callbacks.get());
    assertEquals(AutomaticPrintBatchExecutor.Status.SENT,result.get().status);for(int i=1;i<=3;i++)assertEquals("SENT",journal.state[i]);
  }

}
