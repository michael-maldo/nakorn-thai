package dev.techlabs.staffplatform.identity.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.smtpsettings.*;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import static org.junit.Assert.*;

public class SmtpSettingsAuthorizationTest {
  private FakeAuthBackend auth;private SessionManager sessions;
  private final AtomicInteger io=new AtomicInteger();
  private CountDownLatch entered,release;
  @Before public void setup() throws Exception{
    auth=new FakeAuthBackend();
    AuthBackend backend=new AuthBackend(){
      public Session login(String u,String p)throws IOException{return auth.login(u,p);}
      public Session refresh()throws IOException{return auth.refresh();}
      public Session.User me(String t)throws IOException{return auth.me(t);}
      public void logout()throws IOException{auth.logout();}
      public boolean hasRefresh(){return auth.hasRefresh();}
      public void clearCredentials(){auth.clearCredentials();}
      public JsonObject protectedJson(String path,String csrf,String bearer,JsonObject body,java.util.function.BooleanSupplier allowed)throws IOException{
        assertTrue(allowed.getAsBoolean());io.incrementAndGet();
        if(entered!=null)entered.countDown();
        if(release!=null)try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){throw new IOException(e);}
        return SmtpFixtures.response();
      }
      public JsonObject protectedPost(String p,String csrf,String bearer,JsonObject body,java.util.function.BooleanSupplier allowed)throws IOException{
        JsonObject json=new JsonObject();json.addProperty("status","VALID");
        json.add("configuration",protectedJson(p,csrf,bearer,body,allowed));return json;
      }
    };
    sessions=new SessionManager(()->backend,new FakeAuthBackend.Flags());sessions.start();await(()->!sessions.state().busy);
  }
  @After public void cleanup(){if(release!=null)release.countDown();sessions.close();}
  private static void await(java.util.function.BooleanSupplier condition)throws Exception{
    long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);assertTrue(condition.getAsBoolean());
  }
  private void login()throws Exception{sessions.login("test-admin","test-password");await(()->!sessions.state().busy);}
  private SmtpSettingsRepository repo(){return new SmtpSettingsRepository.Backend(sessions);}
  @Test public void unauthenticatedLoadSaveAndDiagnosticProduceNoIo(){
    assertTrue(repo().load(null).isCompletedExceptionally());
    assertTrue(repo().save(null,4,SmtpFixtures.fields(),new char[0],false).isCompletedExceptionally());
    assertTrue(repo().diagnose(null,4,null).isCompletedExceptionally());assertEquals(0,io.get());
  }
  @Test public void nonAdminProducesNoIo()throws Exception{
    auth.role="FOH";login();assertTrue(repo().load(sessions.adminSessionKey()).isCompletedExceptionally());assertEquals(0,io.get());
  }
  @Test public void adminCanLoadSaveAndTestOnlyThroughFakeBackend()throws Exception{
    login();String key=sessions.adminSessionKey();repo().load(key).get(3,TimeUnit.SECONDS);
    repo().save(key,4,SmtpFixtures.fields(),"fixture-replacement".toCharArray(),false).get(3,TimeUnit.SECONDS);
    repo().diagnose(key,4,null).get(3,TimeUnit.SECONDS);assertEquals(3,io.get());
  }
  @Test public void logoutBeforeStartingRejectsAllOperations()throws Exception{
    login();String key=sessions.adminSessionKey();sessions.logout();
    assertTrue(repo().save(key,4,SmtpFixtures.fields(),new char[0],false).isCompletedExceptionally());
    assertTrue(repo().diagnose(key,4,null).isCompletedExceptionally());assertEquals(0,io.get());
  }
  @Test public void logoutDuringWriteRejectsLateResponse()throws Exception{
    login();entered=new CountDownLatch(1);release=new CountDownLatch(1);
    CompletableFuture<?> future=repo().save(sessions.adminSessionKey(),4,SmtpFixtures.fields(),"fixture-only".toCharArray(),false);
    assertTrue(entered.await(3,TimeUnit.SECONDS));sessions.logout();release.countDown();
    try{future.get(3,TimeUnit.SECONDS);fail("Stale response");}catch(ExecutionException expected){}
    assertEquals(1,io.get());
  }
}
