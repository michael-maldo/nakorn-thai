package dev.techlabs.staffplatform.identity.data;

import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.*;
import org.junit.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import static org.junit.Assert.*;

public class ReservationHttpTest {
  MockWebServer server; HttpAuthBackend backend;
  @Before public void setup() throws Exception {
    server=new MockWebServer();server.start();
    CredentialStore store=new CredentialStore(){public String read(){return "";}public void replace(String s){}public void clear(){}};
    SessionCookieJar jar=new SessionCookieJar(store,server.url("/"));
    Retrofit retrofit=new Retrofit.Builder().baseUrl(server.url("/"))
        .client(new OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false).build())
        .addConverterFactory(GsonConverterFactory.create()).build();
    backend=new HttpAuthBackend(retrofit.create(IdentityApi.class),jar,new FakeAuthBackend.Flags(),retrofit.create(ProtectedApi.class));
  }
  @After public void close() throws Exception {server.shutdown();}
  MockResponse csrf(){return new MockResponse().setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"test\"}");}
  @Test public void readsAvailabilityAndDateFilteredBookings() throws Exception {
    server.enqueue(new MockResponse().setBody("{\"timezone\":\"Australia/Melbourne\"}"));
    assertEquals("Australia/Melbourne",backend.protectedJson("api/restaurant/availability","api/reservations/csrf","Bearer test",null,()->true).get("timezone").getAsString());
    server.enqueue(new MockResponse().setBody("[]"));
    assertEquals(0,backend.protectedArray("api/staff/reservations?date=2030-10-10","Bearer test",()->true).size());
    assertEquals("/api/restaurant/availability",server.takeRequest().getPath());
    assertEquals("/api/staff/reservations?date=2030-10-10",server.takeRequest().getPath());
  }
  @Test public void patchUsesCsrfAndVersionAndDoesNotRetryConflict() throws Exception {
    server.enqueue(csrf());server.enqueue(new MockResponse().setResponseCode(409));
    JsonObject body=new JsonObject();body.addProperty("version",3);body.addProperty("status","CONFIRMED");body.addProperty("staffNote","");
    ApiFailure error=assertThrows(ApiFailure.class,()->backend.protectedPatch("api/staff/reservations/00000000-0000-0000-0000-000000000001","api/reservations/csrf","Bearer test",body,()->true));
    assertEquals(409,error.status);assertEquals("/api/reservations/csrf",server.takeRequest().getPath());
    RecordedRequest patch=server.takeRequest();assertEquals("PATCH",patch.getMethod());
    assertEquals("test",patch.getHeader("X-CSRF-TOKEN"));assertEquals("Bearer test",patch.getHeader("Authorization"));
    assertTrue(patch.getBody().readUtf8().contains("\"version\":3"));assertEquals(2,server.getRequestCount());
  }
  @Test public void revocationAfterCsrfBlocksWrite() throws Exception {
    server.enqueue(csrf());AtomicInteger checks=new AtomicInteger();
    assertThrows(java.io.IOException.class,()->backend.protectedPatch("api/staff/reservations/00000000-0000-0000-0000-000000000001","api/reservations/csrf","Bearer test",new JsonObject(),()->checks.incrementAndGet()==1));
    assertEquals(1,server.getRequestCount());
  }
}
