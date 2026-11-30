package dev.techlabs.staffplatform.identity.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.staffadmin.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import static org.junit.Assert.*;

public class StaffAdminAuthorizationTest {
  FakeAuthBackend auth;SessionManager sessions;AtomicInteger io;CountDownLatch entered,release;boolean failWrite,malformedWrite;
  static final String ID="00000000-0000-0000-0000-000000000001";
  @Before public void setup()throws Exception{
    auth=new FakeAuthBackend();io=new AtomicInteger();
    AuthBackend api=new AuthBackend(){
      public Session login(String u,String p)throws IOException{return auth.login(u,p);}
      public Session refresh()throws IOException{return auth.refresh();}
      public Session.User me(String t)throws IOException{return auth.me(t);}
      public void logout()throws IOException{auth.logout();}
      public boolean hasRefresh(){return auth.hasRefresh();}
      public void clearCredentials(){auth.clearCredentials();}
      public JsonArray protectedArray(String p,String b,java.util.function.BooleanSupplier allowed)throws IOException{
        if(!allowed.getAsBoolean())throw new ApiFailure(401,"revoked");io.incrementAndGet();
        if(entered!=null)entered.countDown();if(release!=null)try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){throw new IOException(e);}
        return JsonParser.parseString("[{\"id\":\""+ID+"\",\"username\":\"test-admin\",\"role\":\"ADMIN\",\"enabled\":true,\"version\":1}]").getAsJsonArray();
      }
      public JsonObject protectedJson(String p,String c,String b,JsonObject body,java.util.function.BooleanSupplier allowed)throws IOException{
        if(!allowed.getAsBoolean())throw new ApiFailure(401,"revoked");io.incrementAndGet();
        if(failWrite)throw new IOException("uncertain");if(malformedWrite)throw new IllegalStateException("malformed response");return null;
      }
      public JsonObject protectedPost(String p,String c,String b,JsonObject body,java.util.function.BooleanSupplier allowed)throws IOException{
        if(!allowed.getAsBoolean())throw new ApiFailure(401,"revoked");io.incrementAndGet();return new JsonObject();
      }
    };
    sessions=new SessionManager(()->api,new FakeAuthBackend.Flags());sessions.start();await(()->!sessions.state().busy);
  }
  void await(java.util.function.BooleanSupplier c)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!c.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);assertTrue(c.getAsBoolean());}
  void login()throws Exception{sessions.login("test-admin","test-password");await(()->!sessions.state().busy);}
  StaffAdminRepository repo(){return new StaffAdminRepository.Backend(sessions);}
  @After public void close(){if(release!=null)release.countDown();sessions.close();}
  @Test public void unauthenticatedAndNonAdminCannotReadOrWrite()throws Exception{
    assertTrue(repo().load(null).isCompletedExceptionally());
    char[] password="fixture-password".toCharArray();
    assertTrue(repo().save(null,null,"fixture","FOH",true,password).isCompletedExceptionally());
    assertArrayEquals(new char[password.length],password);
    auth.role="FOH";login();assertNull(sessions.adminSessionKey());assertEquals(0,io.get());
  }
  @Test public void adminCanReadAndCreateUsingFakeTransport()throws Exception{
    login();String key=sessions.adminSessionKey();assertEquals(1,repo().load(key).get(3,TimeUnit.SECONDS).size());
    char[] pass="test-password-123".toCharArray();repo().save(key,null,"fixture","FOH",true,pass).get(3,TimeUnit.SECONDS);assertEquals(2,io.get());assertArrayEquals(new char[pass.length],pass);
  }
  @Test public void logoutBeforeDispatchRejectsWithoutIo()throws Exception{
    login();String key=sessions.adminSessionKey();sessions.logout();assertTrue(repo().load(key).isCompletedExceptionally());assertEquals(0,io.get());
  }
  @Test public void revokeDuringLoadRejectsResponse()throws Exception{
    login();entered=new CountDownLatch(1);release=new CountDownLatch(1);CompletableFuture<?> f=repo().load(sessions.adminSessionKey());
    assertTrue(entered.await(3,TimeUnit.SECONDS));sessions.logout();release.countDown();assertThrows(ExecutionException.class,()->f.get(3,TimeUnit.SECONDS));
  }
  @Test public void selfUpdateRevokesLocalGrantImmediately()throws Exception{
    login();String key=sessions.adminSessionKey();StaffAdminApi.Account self=repo().load(key).get(3,TimeUnit.SECONDS).get(0);
    CompletableFuture<?> result=repo().save(key,self,self.username,"ADMIN",true,new char[0]);
    assertThrows(ExecutionException.class,()->result.get(3,TimeUnit.SECONDS));assertNull(sessions.adminSessionKey());
  }
  @Test public void malformedSelfUpdateResponseAlsoRevokesGrant()throws Exception{
    login();String key=sessions.adminSessionKey();StaffAdminApi.Account self=repo().load(key).get(3,TimeUnit.SECONDS).get(0);malformedWrite=true;
    assertThrows(ExecutionException.class,()->repo().save(key,self,self.username,"ADMIN",true,new char[0]).get(3,TimeUnit.SECONDS));
    assertNull(sessions.adminSessionKey());
  }
  @Test public void uncertainSelfUpdateAlsoRevokesLocalGrant()throws Exception{
    login();String key=sessions.adminSessionKey();StaffAdminApi.Account self=repo().load(key).get(3,TimeUnit.SECONDS).get(0);failWrite=true;
    assertThrows(ExecutionException.class,()->repo().save(key,self,self.username,"ADMIN",true,new char[0]).get(3,TimeUnit.SECONDS));
    assertNull(sessions.adminSessionKey());
  }
}
