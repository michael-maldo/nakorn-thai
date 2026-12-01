package dev.techlabs.staffplatform.ordering.printing;

import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.model.Order;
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

public class AutomaticPrintBatchExecutorTest {
  static final class Auth implements PrinterAuthorization {
    volatile String key="admin";
    public String sessionKey(Operation o){return key;}
    public AutoCloseable observe(Runnable listener){return ()->{};}
  }
  static final class Journal implements AutomaticPrintBatchExecutor.Journal {
    boolean registered; String[] state={null,"QUEUED","QUEUED","QUEUED"}; int failClaim,failFinish;
    public synchronized boolean register(String b,String o,String d,long n){if(registered)return false;return registered=true;}
    public synchronized int claimNext(String b,String o,long n){
      for(int i=1;i<=3;i++){if("SENT".equals(state[i]))continue;if(!"QUEUED".equals(state[i]))return 0;
        if(i==failClaim)throw new IllegalStateException();state[i]="IN_PROGRESS";return i;}return 0;
    }
    public synchronized boolean finish(String b,String o,int c,String s,long n){if(c==failFinish)throw new IllegalStateException();state[c]=s;return true;}
  }
  Auth auth; Journal journal; ScheduledExecutorService timer; PrinterProfile profile; PrinterConfigurationRepository repo;
  @Before public void setup(){
    auth=new Auth();journal=new Journal();timer=Executors.newSingleThreadScheduledExecutor();profile=new PrinterProfile();
    profile.name="Kitchen";profile.endpoint="printer.test";profile.driver="escpos";profile.compatibilityConfirmed=true;
    repo=new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store(){
      public String read(){return "{\"schemaVersion\":1,\"profiles\":"+new Gson().toJson(Collections.singletonList(profile))+"}";}
      public boolean write(String v){return true;}
    },auth);
  }
  @After public void close(){timer.shutdownNow();}
  Order order(){return new Order("order","123","NEW",1,"PAY_AT_RESTAURANT",null,Collections.emptyList());}
  @Test public void oneFohAndTwoKitchenCopiesWithDuplicateSuppression(){
    List<byte[]> jobs=new ArrayList<>();AtomicInteger format=new AtomicInteger(),closed=new AtomicInteger();
    AutomaticPrintBatchExecutor batch=new AutomaticPrintBatchExecutor(journal,repo,p->new PrinterConnection(){
      public void send(byte[] b){jobs.add(b.clone());}public void close(){closed.incrementAndGet();}
    },auth,Runnable::run,timer,(p,o,m)->{format.incrementAndGet();return AutomaticPrintBatchExecutor.formatCopy(p,o,m);});
    AtomicReference<AutomaticPrintBatchExecutor.Result> r=new AtomicReference<>();batch.execute("backend",order(),"15",r::set);
    assertEquals(AutomaticPrintBatchExecutor.Status.SENT,r.get().status);assertEquals(3,jobs.size());assertEquals(3,closed.get());assertEquals(2,format.get());
    assertFalse(Arrays.equals(jobs.get(0),jobs.get(1)));assertArrayEquals(jobs.get(1),jobs.get(2));
    assertTrue(new String(jobs.get(0),java.nio.charset.StandardCharsets.US_ASCII).contains("FOH COPY"));
    assertTrue(new String(jobs.get(1),java.nio.charset.StandardCharsets.US_ASCII).contains("KITCHEN COPY"));
    for (byte[] bytes : jobs) {
      assertArrayEquals(new byte[]{0x1d, 'V', 'B', 0}, Arrays.copyOfRange(bytes, bytes.length - 4, bytes.length));
    }
    for(int i=1;i<=3;i++)assertEquals("SENT",journal.state[i]);
    batch.execute("backend",order(),"15",r::set);assertEquals(AutomaticPrintBatchExecutor.Status.DUPLICATE,r.get().status);assertEquals(3,jobs.size());
  }
  @Test public void failuresStopAtTheAffectedCopy(){
    for(int failure=1;failure<=3;failure++){
      journal=new Journal();AtomicInteger sends=new AtomicInteger();final int fail=failure;
      AutomaticPrintBatchExecutor batch=new AutomaticPrintBatchExecutor(journal,repo,p->new PrinterConnection(){
        public void send(byte[] b)throws IOException{if(sends.incrementAndGet()==fail)throw new IOException("partial");}public void close(){}
      },auth,Runnable::run,timer,AutomaticPrintBatchExecutor::formatCopy);
      AtomicReference<AutomaticPrintBatchExecutor.Result> r=new AtomicReference<>();batch.execute("backend",order(),"15",r::set);
      assertEquals(AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN,r.get().status);assertEquals(AutomaticPrintBatchExecutor.FailureReason.TRANSPORT,r.get().failureReason);assertEquals(fail,r.get().copy);assertEquals(fail,sends.get());
      for(int i=1;i<fail;i++)assertEquals("SENT",journal.state[i]);assertEquals("OUTCOME_UNKNOWN",journal.state[fail]);
      for(int i=fail+1;i<=3;i++)assertEquals("QUEUED",journal.state[i]);
    }
  }
  @Test public void journalAndConnectionFailuresStopWithoutRetries(){
    AtomicInteger sends=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> r=new AtomicReference<>();
    journal.failClaim=1;
    AutomaticPrintBatchExecutor batch=new AutomaticPrintBatchExecutor(journal,repo,p->new PrinterConnection(){public void send(byte[] b){sends.incrementAndGet();}public void close(){}},auth,Runnable::run,timer,AutomaticPrintBatchExecutor::formatCopy);
    batch.execute("backend",order(),"15",r::set);assertEquals(0,sends.get());
    journal=new Journal();journal.failFinish=1;
    batch=new AutomaticPrintBatchExecutor(journal,repo,p->new PrinterConnection(){public void send(byte[] b){sends.incrementAndGet();}public void close(){}},auth,Runnable::run,timer,AutomaticPrintBatchExecutor::formatCopy);
    batch.execute("backend",order(),"15",r::set);assertEquals(AutomaticPrintBatchExecutor.Status.JOURNAL_ERROR,r.get().status);assertEquals(AutomaticPrintBatchExecutor.FailureReason.JOURNAL,r.get().failureReason);assertEquals("IN_PROGRESS",journal.state[1]);assertEquals(1,sends.get());
    journal=new Journal();batch=new AutomaticPrintBatchExecutor(journal,repo,p->{throw new IOException("unavailable");},auth,Runnable::run,timer,AutomaticPrintBatchExecutor::formatCopy);
    batch.execute("backend",order(),"15",r::set);assertEquals("FAILED_BEFORE_SEND",journal.state[1]);assertEquals("QUEUED",journal.state[2]);
  }
  @Test public void concurrentInstancesSuppressDuplicate() throws Exception {
    ExecutorService pool=Executors.newFixedThreadPool(2); CountDownLatch first=new CountDownLatch(1), release=new CountDownLatch(1), done=new CountDownLatch(2);
    AtomicInteger sends=new AtomicInteger(); List<AutomaticPrintBatchExecutor.Result> results=Collections.synchronizedList(new ArrayList<>());
    PrinterConnectionManager manager=p->new PrinterConnection(){public void send(byte[] b)throws IOException{
      if(sends.incrementAndGet()==1){first.countDown();try{if(!release.await(3,TimeUnit.SECONDS))throw new IOException();}catch(InterruptedException e){throw new IOException(e);}}
    } public void close(){}};
    try {
      AutomaticPrintBatchExecutor a=new AutomaticPrintBatchExecutor(journal,repo,manager,auth,pool,timer,AutomaticPrintBatchExecutor::formatCopy);
      AutomaticPrintBatchExecutor b=new AutomaticPrintBatchExecutor(journal,repo,manager,auth,pool,timer,AutomaticPrintBatchExecutor::formatCopy);
      a.execute("backend",order(),"15",r->{results.add(r);done.countDown();}); assertTrue(first.await(2,TimeUnit.SECONDS));
      b.execute("backend",order(),"15",r->{results.add(r);done.countDown();}); release.countDown(); assertTrue(done.await(3,TimeUnit.SECONDS));
      assertEquals(3,sends.get());assertTrue(results.stream().anyMatch(r->r.status==AutomaticPrintBatchExecutor.Status.SENT));
      assertTrue(results.stream().anyMatch(r->r.status==AutomaticPrintBatchExecutor.Status.DUPLICATE));
    } finally {release.countDown();pool.shutdownNow();}
  }
  @Test public void revocationBetweenCopiesReportsPartialAndPreservesQueued() {
    for(int stop=1;stop<=2;stop++){
      journal=new Journal();auth.key="admin"; final int limit=stop;AtomicInteger sends=new AtomicInteger();
      AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
      AutomaticPrintBatchExecutor b=new AutomaticPrintBatchExecutor(journal,repo,p->new PrinterConnection(){
        public void send(byte[] bytes){if(sends.incrementAndGet()==limit)auth.key=null;} public void close(){}
      },auth,Runnable::run,timer,AutomaticPrintBatchExecutor::formatCopy);
      b.execute("backend",order(),"15",result::set);
      assertEquals(limit,sends.get());assertEquals(AutomaticPrintBatchExecutor.Status.PARTIAL,result.get().status);
      assertEquals(limit,result.get().sentCopies);assertTrue(result.get().registered);
      for(int i=1;i<=limit;i++)assertEquals("SENT",journal.state[i]);
      assertEquals("QUEUED",journal.state[limit+1]);
    }
  }
  @Test public void pinsProfileAndBytesWhenConfigurationChanges(){
    List<String> endpoints=new ArrayList<>();List<byte[]> payloads=new ArrayList<>();AtomicInteger sends=new AtomicInteger();
    AutomaticPrintBatchExecutor b=new AutomaticPrintBatchExecutor(journal,repo,p->{endpoints.add(p.endpoint);return new PrinterConnection(){
      public void send(byte[] bytes){payloads.add(bytes.clone());if(sends.incrementAndGet()==1)profile.endpoint="other.test";}public void close(){}
    };},auth,Runnable::run,timer,AutomaticPrintBatchExecutor::formatCopy);
    AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();b.execute("backend",order(),"15",result::set);
    assertEquals(AutomaticPrintBatchExecutor.Status.SENT,result.get().status);
    assertEquals(Arrays.asList("printer.test","printer.test","printer.test"),endpoints);
    assertFalse(Arrays.equals(payloads.get(0),payloads.get(1)));assertArrayEquals(payloads.get(1),payloads.get(2));
    journal=new Journal(); endpoints.clear();
    b=new AutomaticPrintBatchExecutor(journal,repo,p->{endpoints.add(p.endpoint);return new PrinterConnection(){public void send(byte[] bytes){} public void close(){}};},auth,Runnable::run,timer,AutomaticPrintBatchExecutor::formatCopy);
    b.execute("backend",order(),"15",result::set);assertEquals(Arrays.asList("other.test","other.test","other.test"),endpoints);
  }
  @Test public void formattingFailureAfterRegistrationDoesNotReplay(){
    AtomicInteger opens=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    AutomaticPrintBatchExecutor b=new AutomaticPrintBatchExecutor(journal,repo,p->{opens.incrementAndGet();return null;},auth,Runnable::run,timer,(p,o,m)->{throw new IllegalStateException();});
    b.execute("backend",order(),"15",result::set);assertTrue(result.get().registered);assertEquals(0,opens.get());
    assertEquals("QUEUED",journal.state[1]);b.execute("backend",order(),"15",result::set);
    assertEquals(AutomaticPrintBatchExecutor.Status.DUPLICATE,result.get().status);
  }

  @Test public void replacedSessionWhileWaitingNeverOpensPrinter() throws Exception {
    ExecutorService pool=Executors.newSingleThreadExecutor();CountDownLatch started=new CountDownLatch(1),done=new CountDownLatch(1);
    AtomicInteger opens=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    try(dev.techlabs.staffplatform.printing.PrinterJobSerializer.Ownership lock=dev.techlabs.staffplatform.printing.PrinterJobSerializer.process().acquire(profile)){
      AutomaticPrintBatchExecutor b=new AutomaticPrintBatchExecutor(journal,repo,p->{opens.incrementAndGet();return null;},auth,
          command->pool.execute(()->{started.countDown();command.run();}),timer,AutomaticPrintBatchExecutor::formatCopy);
      b.execute("backend",order(),"15",r->{result.set(r);done.countDown();});assertTrue(started.await(2,TimeUnit.SECONDS));auth.key="different-session";
    }
    try {assertTrue(done.await(3,TimeUnit.SECONDS));assertEquals(0,opens.get());assertFalse(result.get().registered);}
    finally {pool.shutdownNow();}
  }
  @Test public void interruptBetweenCopiesStopsAndPreservesSentState(){
    AtomicInteger sends=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    AutomaticPrintBatchExecutor b=new AutomaticPrintBatchExecutor(journal,repo,p->new PrinterConnection(){
      public void send(byte[] bytes){sends.incrementAndGet();Thread.currentThread().interrupt();}public void close(){}
    },auth,Runnable::run,timer,AutomaticPrintBatchExecutor::formatCopy);
    try {b.execute("backend",order(),"15",result::set);assertEquals(1,sends.get());assertEquals(AutomaticPrintBatchExecutor.Status.PARTIAL,result.get().status);
      assertEquals("SENT",journal.state[1]);assertEquals("QUEUED",journal.state[2]);assertTrue(Thread.currentThread().isInterrupted());}
    finally {Thread.interrupted();}
  }

  @Test public void journalExceptionsRequireInspection() {
    for (boolean registration : new boolean[]{true,false}) {
      AutomaticPrintBatchExecutor.Journal failing=new AutomaticPrintBatchExecutor.Journal(){
        public boolean register(String b,String o,String d,long n){if(registration)throw new IllegalStateException();return true;}
        public int claimNext(String b,String o,long n){throw new IllegalStateException();}
        public boolean finish(String b,String o,int c,String state,long n){throw new AssertionError();}
      };
      AtomicInteger opens=new AtomicInteger();AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
      AutomaticPrintBatchExecutor b=new AutomaticPrintBatchExecutor(failing,repo,p->{opens.incrementAndGet();return null;},auth,Runnable::run,timer,AutomaticPrintBatchExecutor::formatCopy);
      b.execute("backend",order(),"15",result::set);
      assertEquals(AutomaticPrintBatchExecutor.Status.JOURNAL_ERROR,result.get().status);
      assertEquals(registration,result.get().registrationUncertain);assertEquals(!registration,result.get().registered);
      assertEquals(0,result.get().sentCopies);assertEquals(0,opens.get());
    }
  }
  @Test public void revokedAfterOpenClosesAndNeverSends() {
    AtomicInteger opens=new AtomicInteger(), closes=new AtomicInteger(), sends=new AtomicInteger();
    AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    AutomaticPrintBatchExecutor b=new AutomaticPrintBatchExecutor(journal,repo,p->{opens.incrementAndGet();auth.key=null;return new PrinterConnection(){
      public void send(byte[] bytes){sends.incrementAndGet();}public void close(){closes.incrementAndGet();}
    };},auth,Runnable::run,timer,AutomaticPrintBatchExecutor::formatCopy);
    b.execute("backend",order(),"15",result::set);
    assertEquals(1,opens.get());assertEquals(1,closes.get());assertEquals(0,sends.get());
    assertEquals("FAILED_BEFORE_SEND",journal.state[1]);assertEquals("QUEUED",journal.state[2]);
    assertEquals(AutomaticPrintBatchExecutor.Status.FAILED_BEFORE_SEND,result.get().status);
    assertTrue(result.get().registered);assertEquals(0,result.get().sentCopies);
  }

}
