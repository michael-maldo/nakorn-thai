package dev.techlabs.staffplatform.identity.data;
import com.google.gson.*;
import dev.techlabs.staffplatform.features.restaurantscheduling.*;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import static org.junit.Assert.*;
public class RestaurantSchedulingAuthorizationTest {
  FakeAuthBackend auth;SessionManager sessions;AtomicInteger io=new AtomicInteger();CountDownLatch entered,release;
  @Before public void setup()throws Exception{
    auth=new FakeAuthBackend();
    AuthBackend backend=new AuthBackend(){
      public Session login(String u,String p)throws IOException{return auth.login(u,p);}
      public Session refresh()throws IOException{return auth.refresh();}
      public Session.User me(String t)throws IOException{return auth.me(t);}
      public void logout()throws IOException{auth.logout();}
      public boolean hasRefresh(){return auth.hasRefresh();}
      public void clearCredentials(){auth.clearCredentials();}
      void request(java.util.function.BooleanSupplier allowed)throws IOException{
        if(!allowed.getAsBoolean())throw new dev.techlabs.staffplatform.shared.network.ApiFailure(401,"Session changed.");io.incrementAndGet();if(entered!=null)entered.countDown();
        if(release!=null)try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){throw new IOException(e);}
      }
      public JsonObject protectedJson(String p,String c,String b,JsonObject body,java.util.function.BooleanSupplier a)throws IOException{request(a);return SchedulingFixtures.response();}
      public JsonObject protectedPost(String p,String c,String b,JsonObject body,java.util.function.BooleanSupplier a)throws IOException{request(a);return new JsonObject();}
      public void protectedDelete(String p,String c,String b,java.util.function.BooleanSupplier a)throws IOException{request(a);}
    };
    sessions=new SessionManager(()->backend,new FakeAuthBackend.Flags());sessions.start();await(()->!sessions.state().busy);
  }
  @After public void cleanup(){if(release!=null)release.countDown();sessions.close();}
  void await(java.util.function.BooleanSupplier test)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!test.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);assertTrue(test.getAsBoolean());}
  void login()throws Exception{sessions.login("test-admin","test-password");await(()->!sessions.state().busy);}
  RestaurantSchedulingRepository repo(){return new RestaurantSchedulingRepository.Backend(sessions);}
  @Test public void unauthenticatedReadsAndMutationsProduceNoIo(){
    assertTrue(repo().load(null).isCompletedExceptionally());assertTrue(repo().mutate(null,"POST","/hours",new JsonObject()).isCompletedExceptionally());assertEquals(0,io.get());
  }
  @Test public void nonAdminCannotReadOrMutate()throws Exception{
    auth.role="FOH";login();assertTrue(repo().load(sessions.adminSessionKey()).isCompletedExceptionally());assertEquals(0,io.get());
  }
  @Test public void adminMutationsReloadAuthoritativeData()throws Exception{
    login();String key=sessions.adminSessionKey();repo().load(key).get(3,TimeUnit.SECONDS);
    repo().mutate(key,"PUT","/settings",RestaurantSchedulingApi.timezoneBody("Pacific/Auckland",3)).get(3,TimeUnit.SECONDS);
    repo().mutate(key,"POST","/closed-dates",new JsonObject()).get(3,TimeUnit.SECONDS);
    repo().mutate(key,"DELETE","/hours/"+SchedulingFixtures.WINDOW+"?version=4",null).get(3,TimeUnit.SECONDS);assertEquals(7,io.get());
  }
  @Test public void logoutBeforeMutationProducesNoIo()throws Exception{
    login();String key=sessions.adminSessionKey();sessions.logout();assertTrue(repo().mutate(key,"DELETE","/hours/"+SchedulingFixtures.WINDOW+"?version=4",null).isCompletedExceptionally());assertEquals(0,io.get());
  }
  @Test public void revocationDuringMutationPreventsReloadAndRejectsResult()throws Exception{
    login();entered=new CountDownLatch(1);release=new CountDownLatch(1);
    CompletableFuture<?> pending=repo().mutate(sessions.adminSessionKey(),"POST","/hours",new JsonObject());
    assertTrue(entered.await(3,TimeUnit.SECONDS));sessions.logout();release.countDown();
    assertThrows(ExecutionException.class,()->pending.get(3,TimeUnit.SECONDS));assertEquals(1,io.get());
  }
}
