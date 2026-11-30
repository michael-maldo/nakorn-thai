package dev.techlabs.staffplatform.identity.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.homepage.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import static org.junit.Assert.*;

public class HomePageAuthorizationTest {
  FakeAuthBackend auth;SessionManager sessions;AtomicInteger calls;CountDownLatch entered,release;
  @Before public void setup()throws Exception{
    auth=new FakeAuthBackend();calls=new AtomicInteger();
    AuthBackend backend=new AuthBackend(){
      public Session login(String u,String p)throws IOException{return auth.login(u,p);}
      public Session refresh()throws IOException{return auth.refresh();}
      public Session.User me(String t)throws IOException{return auth.me(t);}
      public void logout()throws IOException{auth.logout();}
      public boolean hasRefresh(){return auth.hasRefresh();}
      public void clearCredentials(){auth.clearCredentials();}
      public JsonObject protectedJson(String path,String csrf,String bearer,JsonObject body,java.util.function.BooleanSupplier allowed)throws IOException{
        if(!allowed.getAsBoolean())throw new ApiFailure(401,"revoked");calls.incrementAndGet();
        if(entered!=null)entered.countDown();
        if(release!=null)try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){throw new IOException(e);}
        return JsonParser.parseString("{\"version\":1,\"collectionIds\":[],\"collections\":[]}").getAsJsonObject();
      }
    };
    sessions=new SessionManager(()->backend,new FakeAuthBackend.Flags());sessions.start();await(()->!sessions.state().busy);
  }
  void await(java.util.function.BooleanSupplier condition)throws Exception{
    long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);assertTrue(condition.getAsBoolean());
  }
  void login()throws Exception{sessions.login("test-admin","test-password");await(()->!sessions.state().busy);}
  HomePageRepository repo(){return new HomePageRepository.Backend(sessions);}
  @After public void close(){if(release!=null)release.countDown();sessions.close();}
  @Test public void anonymousAndNonAdminCannotReadOrWrite()throws Exception{
    assertTrue(repo().load(null).isCompletedExceptionally());auth.role="FOH";login();
    assertNull(sessions.adminSessionKey());assertTrue(repo().load(null).isCompletedExceptionally());assertEquals(0,calls.get());
  }
  @Test public void adminReadAndSaveReuseSessionGuard()throws Exception{
    login();String key=sessions.adminSessionKey();HomePageApi.Snapshot settings=repo().load(key).get(3,TimeUnit.SECONDS);
    repo().save(key,settings,settings.ids).get(3,TimeUnit.SECONDS);assertEquals(2,calls.get());
  }
  @Test public void logoutBeforeRequestPreventsIo()throws Exception{
    login();String key=sessions.adminSessionKey();sessions.logout();
    assertTrue(repo().load(key).isCompletedExceptionally());assertEquals(0,calls.get());
  }
  @Test public void revokedWhileLoadingRejectsLateResponse()throws Exception{
    login();entered=new CountDownLatch(1);release=new CountDownLatch(1);
    CompletableFuture<?> request=repo().load(sessions.adminSessionKey());assertTrue(entered.await(3,TimeUnit.SECONDS));
    sessions.logout();release.countDown();assertThrows(ExecutionException.class,()->request.get(3,TimeUnit.SECONDS));
  }
}
