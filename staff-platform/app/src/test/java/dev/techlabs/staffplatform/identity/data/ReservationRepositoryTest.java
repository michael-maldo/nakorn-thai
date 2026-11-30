package dev.techlabs.staffplatform.identity.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.reservations.*;
import java.io.IOException;
import java.time.LocalDate;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.*;
import static org.junit.Assert.*;

public class ReservationRepositoryTest {
  static final class Backend implements AuthBackend {
    final FakeAuthBackend auth=new FakeAuthBackend();
    String rows="[]";boolean offline;
    AtomicInteger writes=new AtomicInteger();
    public Session login(String u,String p)throws IOException{return auth.login(u,p);}
    public Session refresh()throws IOException{return auth.refresh();}
    public Session.User me(String token)throws IOException{return auth.me(token);}
    public void logout()throws IOException{auth.logout();}
    public boolean hasRefresh(){return auth.hasRefresh();}
    public void clearCredentials(){auth.clearCredentials();}
    public JsonObject protectedJson(String path,String csrf,String bearer,JsonObject body,BooleanSupplier allowed)throws IOException{
      if(offline)throw new IOException("offline");
      return JsonParser.parseString("{\"timezone\":\"Australia/Melbourne\"}").getAsJsonObject();
    }
    public JsonArray protectedArray(String path,String bearer,BooleanSupplier allowed)throws IOException{
      if(offline)throw new IOException("offline");
      return JsonParser.parseString(rows).getAsJsonArray();
    }
    public JsonObject protectedPatch(String path,String csrf,String bearer,JsonObject body,BooleanSupplier allowed)throws IOException{
      if(!allowed.getAsBoolean())throw new IOException("revoked");
      writes.incrementAndGet();return null;
    }
  }
  Backend backend;SessionManager sessions;ReservationRepository repo;
  void await(BooleanSupplier c)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);while(!c.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(5);assertTrue(c.getAsBoolean());}
  @Before public void setup()throws Exception{
    backend=new Backend();sessions=new SessionManager(()->backend,new FakeAuthBackend.Flags());sessions.start();await(()->!sessions.state().busy);
    sessions.login("test-admin","test-password");await(()->!sessions.state().busy);assertNotNull(sessions.adminSessionKey());repo=new ReservationRepository(sessions);
  }
  @After public void close(){sessions.close();}
  @Test public void loadEmptyAndNetworkFailureAreDistinct()throws Exception{
    String key=repo.key();assertEquals("Australia/Melbourne",repo.timezone(key).get(3,TimeUnit.SECONDS));
    assertTrue(repo.load(key,LocalDate.of(2030,10,10)).get(3,TimeUnit.SECONDS).isEmpty());
    backend.offline=true;assertThrows(ExecutionException.class,()->repo.load(key,LocalDate.of(2030,10,10)).get(3,TimeUnit.SECONDS));
  }
  @Test public void malformedAndWrongLocalDateAreRejected(){
    String key=repo.key();backend.rows="[{\"id\":\"00000000-0000-0000-0000-000000000001\",\"customerName\":\"Fixture\",\"partySize\":2,\"requestedAt\":\"2030-10-11T00:30:00\",\"status\":\"REQUESTED\",\"version\":0}]";
    assertThrows(ExecutionException.class,()->repo.load(key,LocalDate.of(2030,10,10)).get(3,TimeUnit.SECONDS));
  }
  @Test public void signedOutSessionCannotWrite()throws Exception{
    String old=repo.key();Reservation row=new Reservation();row.id="00000000-0000-0000-0000-000000000001";row.status="REQUESTED";
    sessions.logout();
    assertThrows(ExecutionException.class,()->repo.update(old,row,"CONFIRMED","").get(3,TimeUnit.SECONDS));
    assertEquals(0,backend.writes.get());
  }
}
