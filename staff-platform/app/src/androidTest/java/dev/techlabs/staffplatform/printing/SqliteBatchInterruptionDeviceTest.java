package dev.techlabs.staffplatform.printing;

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
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SqliteBatchInterruptionDeviceTest {
  static class Auth implements PrinterAuthorization {volatile String key="A";public String sessionKey(Operation o){return key;}public AutoCloseable observe(Runnable r){return ()->{};}}
  void run(boolean interrupt) {
    Context context=ApplicationProvider.getApplicationContext();String name="interrupt-"+UUID.randomUUID()+".db";
    ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();Auth auth=new Auth();AtomicInteger sends=new AtomicInteger(),closes=new AtomicInteger(),opens=new AtomicInteger();
    PrinterProfile p=new PrinterProfile();p.name="synthetic";p.endpoint="printer.test";p.driver="escpos";p.compatibilityConfirmed=true;
    PrinterConfigurationRepository repo=new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store(){public String read(){return "{\"schemaVersion\":1,\"profiles\":"+new Gson().toJson(Collections.singletonList(p))+"}";}public boolean write(String s){return true;}},auth);
    Order order=new Order("id","123","NEW",1,"PAY_AT_RESTAURANT",null,Collections.emptyList());AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();
    AutomaticPrintLedger ledger=new AutomaticPrintLedger(context,name);
    try {
      AutomaticPrintBatchExecutor batch=new AutomaticPrintBatchExecutor(ledger,repo,q->{opens.incrementAndGet();return new PrinterConnection(){
        public void send(byte[] b)throws IOException{int n=sends.incrementAndGet();if(!interrupt&&n==1)auth.key=null;if(interrupt&&n==2){Thread.currentThread().interrupt();throw new IOException("interrupted");}}
        public void close(){closes.incrementAndGet();}};},auth,Runnable::run,timer);
      batch.execute("backend",order,"15",result::set);Thread.interrupted();
      assertEquals(interrupt?AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN:AutomaticPrintBatchExecutor.Status.PARTIAL,result.get().status);
      assertEquals(interrupt?2:1,sends.get());assertEquals(sends.get(),closes.get());
      ledger.close();ledger=new AutomaticPrintLedger(context,name);
      assertEquals("SENT",ledger.state("backend","id",1));assertEquals(interrupt?"OUTCOME_UNKNOWN":"QUEUED",ledger.state("backend","id",2));assertEquals("QUEUED",ledger.state("backend","id",3));
      auth.key="B";int before=opens.get();batch=new AutomaticPrintBatchExecutor(ledger,repo,q->{opens.incrementAndGet();return null;},auth,Runnable::run,timer);
      batch.execute("backend",order,"15",result::set);assertEquals(AutomaticPrintBatchExecutor.Status.DUPLICATE,result.get().status);assertEquals(before,opens.get());
    } finally {Thread.interrupted();ledger.close();timer.shutdownNow();context.deleteDatabase(name);}
  }
  @Test public void interruptedSecondCopyPersistsUnknown(){run(true);}
  @Test public void revokedBetweenCopiesPersistsUnsent(){run(false);}
  @Test public void deadlineDuringCopyTwoPersistsUnknownAfterReopen(){
    Context context=ApplicationProvider.getApplicationContext();String name="deadline-"+UUID.randomUUID()+".db";
    class Task implements ScheduledFuture<Object>{final Runnable r;boolean cancelled;Task(Runnable r){this.r=r;}public boolean cancel(boolean x){cancelled=true;return true;}public boolean isCancelled(){return cancelled;}public boolean isDone(){return cancelled;}public Object get(){return null;}public Object get(long n,TimeUnit u){return null;}public long getDelay(TimeUnit u){return 0;}public int compareTo(Delayed d){return 0;}}
    class Timer extends ScheduledThreadPoolExecutor {final List<Task> tasks=new ArrayList<>();Timer(){super(1);}@Override public ScheduledFuture<?> schedule(Runnable r,long delay,TimeUnit unit){assertEquals(8000,unit.toMillis(delay));Task t=new Task(r);tasks.add(t);return t;}}
    Timer timer=new Timer();Auth auth=new Auth();AtomicInteger sends=new AtomicInteger(),closes=new AtomicInteger(),opens=new AtomicInteger();
    PrinterProfile p=new PrinterProfile();p.name="synthetic";p.endpoint="printer.test";p.driver="escpos";p.compatibilityConfirmed=true;
    PrinterConfigurationRepository repo=new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store(){public String read(){return "{\"schemaVersion\":1,\"profiles\":"+new Gson().toJson(Collections.singletonList(p))+"}";}public boolean write(String s){return true;}},auth);
    Order order=new Order("id","123","NEW",1,"PAY_AT_RESTAURANT",null,Collections.emptyList());AtomicReference<AutomaticPrintBatchExecutor.Result> result=new AtomicReference<>();AutomaticPrintLedger ledger=new AutomaticPrintLedger(context,name);
    try{
      AutomaticPrintBatchExecutor batch=new AutomaticPrintBatchExecutor(ledger,repo,q->{opens.incrementAndGet();return new PrinterConnection(){public void send(byte[] b)throws IOException{if(sends.incrementAndGet()==2){timer.tasks.get(1).r.run();throw new IOException("deadline closed connection");}}public void close(){closes.incrementAndGet();}};},auth,Runnable::run,timer);
      batch.execute("backend",order,"15",result::set);assertEquals(AutomaticPrintBatchExecutor.Status.OUTCOME_UNKNOWN,result.get().status);assertEquals(2,sends.get());assertEquals(2,closes.get());
      ledger.close();ledger=new AutomaticPrintLedger(context,name);assertEquals("SENT",ledger.state("backend","id",1));assertEquals("OUTCOME_UNKNOWN",ledger.state("backend","id",2));assertEquals("QUEUED",ledger.state("backend","id",3));
      int before=opens.get();batch=new AutomaticPrintBatchExecutor(ledger,repo,q->{opens.incrementAndGet();return null;},auth,Runnable::run,timer);batch.execute("backend",order,"15",result::set);assertEquals(AutomaticPrintBatchExecutor.Status.DUPLICATE,result.get().status);assertEquals(before,opens.get());
    }finally{ledger.close();timer.shutdownNow();context.deleteDatabase(name);}
  }

}
