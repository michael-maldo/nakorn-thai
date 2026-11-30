package dev.techlabs.staffplatform.identity.data;
import com.google.gson.*;
import dev.techlabs.staffplatform.features.restaurantscheduling.*;
import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import org.junit.*;
import static org.junit.Assert.*;
public class RestaurantSchedulingHttpTest {
  MockWebServer server;HttpAuthBackend backend;
  @Before public void setup()throws Exception{
    server=new MockWebServer();server.start();
    CredentialStore store=new CredentialStore(){public String read(){return "";}public void replace(String s){}public void clear(){}};
    SessionCookieJar jar=new SessionCookieJar(store,server.url("/"));
    Retrofit retrofit=new Retrofit.Builder().baseUrl(server.url("/")).client(new OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false).build()).addConverterFactory(GsonConverterFactory.create()).build();
    backend=new HttpAuthBackend(retrofit.create(IdentityApi.class),jar,new FakeAuthBackend.Flags(),retrofit.create(ProtectedApi.class));
  }
  @After public void cleanup()throws Exception{server.shutdown();}
  MockResponse csrf(){return new MockResponse().setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"fixture-csrf\"}").addHeader("Set-Cookie","JSESSIONID=fixture; Path=/; HttpOnly");}
  @Test public void scheduleGetUsesBearerAndExactPath()throws Exception{
    server.enqueue(new MockResponse().setBody(SchedulingFixtures.response().toString()));
    RestaurantSchedulingApi.decode(backend.protectedJson(RestaurantSchedulingApi.PATH+"/schedule",RestaurantSchedulingApi.CSRF,"Bearer fixture",null,()->true));
    RecordedRequest r=server.takeRequest();assertEquals("GET",r.getMethod());assertEquals("/api/staff/restaurant/schedule",r.getPath());assertEquals("Bearer fixture",r.getHeader("Authorization"));
  }
  @Test public void timezonePutUsesDedicatedVersionAndCsrf()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setBody("{}"));
    backend.protectedJson(RestaurantSchedulingApi.PATH+"/settings",RestaurantSchedulingApi.CSRF,"Bearer fixture",RestaurantSchedulingApi.timezoneBody("Pacific/Auckland",3),()->true);
    assertEquals("/api/staff/restaurant/csrf",server.takeRequest().getPath());RecordedRequest r=server.takeRequest();
    assertEquals("PUT",r.getMethod());assertEquals("fixture-csrf",r.getHeader("X-CSRF-TOKEN"));assertTrue(r.getHeader("Cookie").contains("JSESSIONID=fixture"));assertTrue(r.getBody().readUtf8().contains("\"version\":3"));
  }
  @Test public void createPostUsesWholeSecondTimes()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setResponseCode(201).setBody("{}"));
    backend.protectedPost(RestaurantSchedulingApi.PATH+"/hours",RestaurantSchedulingApi.CSRF,"Bearer fixture",RestaurantSchedulingApi.windowBody(SchedulingFixtures.snapshot().hours.get(0)),()->true);
    server.takeRequest();RecordedRequest r=server.takeRequest();assertEquals("POST",r.getMethod());assertTrue(r.getBody().readUtf8().contains("00:00:03"));
  }
  @Test public void deleteAcceptsNoContentAndPinsCsrfCookieAndVersion()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setResponseCode(204));
    backend.protectedDelete(RestaurantSchedulingApi.PATH+"/hours/"+SchedulingFixtures.WINDOW+"?version=4",RestaurantSchedulingApi.CSRF,"Bearer fixture",()->true);
    assertEquals("/api/staff/restaurant/csrf",server.takeRequest().getPath());RecordedRequest r=server.takeRequest();
    assertEquals("DELETE",r.getMethod());assertTrue(r.getPath().endsWith("?version=4"));assertEquals(0,r.getBodySize());
    assertEquals("Bearer fixture",r.getHeader("Authorization"));assertEquals("fixture-csrf",r.getHeader("X-CSRF-TOKEN"));assertTrue(r.getHeader("Cookie").contains("JSESSIONID=fixture"));
  }
  @Test public void closedDateDeleteUsesSameTransport()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setResponseCode(204));
    backend.protectedDelete(RestaurantSchedulingApi.PATH+"/closed-dates/"+SchedulingFixtures.CLOSURE+"?version=5",RestaurantSchedulingApi.CSRF,"Bearer fixture",()->true);
    server.takeRequest();assertEquals("/api/staff/restaurant/closed-dates/"+SchedulingFixtures.CLOSURE+"?version=5",server.takeRequest().getPath());
  }
  @Test public void revokedBeforeDeleteProducesNoIo()throws Exception{
    assertThrows(ApiFailure.class,()->backend.protectedDelete(RestaurantSchedulingApi.PATH+"/hours/"+SchedulingFixtures.WINDOW+"?version=4",RestaurantSchedulingApi.CSRF,"Bearer fixture",()->false));assertEquals(0,server.getRequestCount());
  }
  @Test public void revokedAfterCsrfDoesNotDelete()throws Exception{
    server.enqueue(csrf());AtomicInteger checks=new AtomicInteger();
    assertThrows(ApiFailure.class,()->backend.protectedDelete(RestaurantSchedulingApi.PATH+"/hours/"+SchedulingFixtures.WINDOW+"?version=4",RestaurantSchedulingApi.CSRF,"Bearer fixture",()->checks.incrementAndGet()==1));assertEquals(1,server.getRequestCount());
  }
  @Test public void invalidCsrfNeverDeletes()throws Exception{
    server.enqueue(new MockResponse().setBody("{\"headerName\":\"Unexpected\",\"token\":\"fixture\"}"));
    assertThrows(java.io.IOException.class,()->backend.protectedDelete(RestaurantSchedulingApi.PATH+"/hours/"+SchedulingFixtures.WINDOW+"?version=4",RestaurantSchedulingApi.CSRF,"Bearer fixture",()->true));assertEquals(1,server.getRequestCount());
  }
  @Test public void uncertainDeleteIsNotReplayed()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
    assertThrows(java.io.IOException.class,()->backend.protectedDelete(RestaurantSchedulingApi.PATH+"/hours/"+SchedulingFixtures.WINDOW+"?version=4",RestaurantSchedulingApi.CSRF,"Bearer fixture",()->true));assertEquals(2,server.getRequestCount());
  }
}
