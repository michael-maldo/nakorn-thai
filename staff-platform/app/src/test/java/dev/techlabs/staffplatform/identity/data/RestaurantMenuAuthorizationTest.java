package dev.techlabs.staffplatform.identity.data;
import com.google.gson.*;
import dev.techlabs.staffplatform.features.restaurantmenu.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import static org.junit.Assert.*;
public class RestaurantMenuAuthorizationTest{
  FakeAuthBackend auth;SessionManager sessions;FakeMenuRepository fixture;
  String failPath;int failStatus=503;boolean malformedGroups;
  AtomicInteger io=new AtomicInteger();CountDownLatch entered,release;
  @Before public void setup()throws Exception{
    auth=new FakeAuthBackend();fixture=new FakeMenuRepository();
    AuthBackend backend=new AuthBackend(){
      public Session login(String u,String p)throws IOException{return auth.login(u,p);}public Session refresh()throws IOException{return auth.refresh();}
      public Session.User me(String t)throws IOException{return auth.me(t);}public void logout()throws IOException{auth.logout();}
      public boolean hasRefresh(){return auth.hasRefresh();}public void clearCredentials(){auth.clearCredentials();}
      void check(java.util.function.BooleanSupplier allowed)throws IOException{
        if(!allowed.getAsBoolean())throw new ApiFailure(401,"revoked");io.incrementAndGet();
        if(entered!=null)entered.countDown();if(release!=null)try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){throw new IOException(e);}
      }
      public JsonObject protectedJson(String p,String c,String b,JsonObject body,java.util.function.BooleanSupplier a)throws IOException{check(a);if(p.equals(failPath))throw new ApiFailure(failStatus,"private-server-value");return fixture.menu;}
      public JsonArray protectedArray(String p,String b,java.util.function.BooleanSupplier a)throws IOException{check(a);if(p.equals(failPath))throw new ApiFailure(failStatus,"private-server-value");if(malformedGroups&&p.endsWith("/option-groups")){JsonArray bad=new JsonArray();bad.add(new JsonObject());return bad;}return p.endsWith("collections")?fixture.collections:p.contains("/items/")?fixture.assigned:fixture.groups;}
      public JsonObject protectedPost(String p,String c,String b,JsonObject body,java.util.function.BooleanSupplier a)throws IOException{check(a);return new JsonObject();}
      public void protectedDelete(String p,String c,String b,java.util.function.BooleanSupplier a)throws IOException{check(a);}
      public void protectedUpload(String p,String c,String b,Map<String,String> f,byte[] data,String mime,java.util.function.BooleanSupplier a)throws IOException{check(a);}
    };
    sessions=new SessionManager(()->backend,new FakeAuthBackend.Flags());sessions.start();await(()->!sessions.state().busy);
  }
  @After public void cleanup(){if(release!=null)release.countDown();sessions.close();}
  void await(java.util.function.BooleanSupplier test)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!test.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);assertTrue(test.getAsBoolean());}
  void login()throws Exception{sessions.login("test-admin","test-password");await(()->!sessions.state().busy);}
  RestaurantMenuRepository repo(){return new RestaurantMenuRepository.Backend(sessions);}
  @Test public void optionalGroupFailureIsExplicitAndDoesNotFabricateEmptyLibrary()throws Exception{
    login();failPath="api/staff/menu/option-groups";RestaurantMenuRepository.Catalog catalog=repo().load(sessions.adminSessionKey()).get(3,TimeUnit.SECONDS);
    assertFalse(catalog.optionsAvailable());assertTrue(catalog.optionsError().contains("HTTP 503"));
    assertFalse(catalog.optionsError().contains("private-server-value"));assertTrue(sessions.isAdmin());
  }
  @Test public void malformedOptionalGroupsDoNotBlockRequiredCatalog()throws Exception{
    login();malformedGroups=true;RestaurantMenuRepository.Catalog catalog=repo().load(sessions.adminSessionKey()).get(3,TimeUnit.SECONDS);
    assertFalse(catalog.optionsAvailable());assertTrue(catalog.optionsError().contains("option-groups"));
  }
  @Test public void eachRequiredEndpointFailurePreventsCatalogLoad()throws Exception{
    login();String key=sessions.adminSessionKey();
    for(String path:Arrays.asList("api/staff/menu/items","api/staff/menu/collections")){
      failPath=path;assertThrows(ExecutionException.class,()->repo().load(key).get(3,TimeUnit.SECONDS));
    }
  }
  @Test public void optionGroup401IsNeverDowngradedToPartialSuccess()throws Exception{
    login();failPath="api/staff/menu/option-groups";failStatus=401;
    assertThrows(ExecutionException.class,()->repo().load(sessions.adminSessionKey()).get(3,TimeUnit.SECONDS));
  }
  @Test public void optionGroup403IsNeverDowngradedToPartialSuccess()throws Exception{
    login();failPath="api/staff/menu/option-groups";failStatus=403;
    assertThrows(ExecutionException.class,()->repo().load(sessions.adminSessionKey()).get(3,TimeUnit.SECONDS));
  }
  @Test public void unauthenticatedCannotReadMutateOrUpload(){
    assertTrue(repo().load(null).isCompletedExceptionally());assertTrue(repo().mutate(null,"POST","/items",new JsonObject()).isCompletedExceptionally());
    assertTrue(repo().upload(null,FakeMenuRepository.ITEM,Collections.emptyMap(),null,null).isCompletedExceptionally());assertEquals(0,io.get());
  }
  @Test public void nonAdminCannotAccessMenu()throws Exception{auth.role="FOH";login();assertTrue(repo().load(sessions.adminSessionKey()).isCompletedExceptionally());assertEquals(0,io.get());}
  @Test public void adminCanUseAllOperationsWithFakeBackend()throws Exception{
    login();String key=sessions.adminSessionKey();repo().load(key).get(3,TimeUnit.SECONDS);repo().assignments(key,FakeMenuRepository.ITEM).get(3,TimeUnit.SECONDS);
    repo().mutate(key,"POST","/items",new JsonObject()).get(3,TimeUnit.SECONDS);
    repo().mutate(key,"DELETE","/collections/"+FakeMenuRepository.COLLECTION+"?version=2",null).get(3,TimeUnit.SECONDS);
    repo().upload(key,FakeMenuRepository.ITEM,Collections.emptyMap(),null,null).get(3,TimeUnit.SECONDS);assertEquals(7,io.get());
  }
  @Test public void logoutBeforeOperationPreventsIo()throws Exception{login();String key=sessions.adminSessionKey();sessions.logout();assertTrue(repo().mutate(key,"PUT","/items/"+FakeMenuRepository.ITEM,new JsonObject()).isCompletedExceptionally());assertEquals(0,io.get());}
  @Test public void logoutDuringWriteRejectsStaleResult()throws Exception{
    login();entered=new CountDownLatch(1);release=new CountDownLatch(1);CompletableFuture<?> result=repo().mutate(sessions.adminSessionKey(),"POST","/items",new JsonObject());
    assertTrue(entered.await(3,TimeUnit.SECONDS));sessions.logout();release.countDown();assertThrows(ExecutionException.class,()->result.get(3,TimeUnit.SECONDS));assertEquals(1,io.get());
  }
}
