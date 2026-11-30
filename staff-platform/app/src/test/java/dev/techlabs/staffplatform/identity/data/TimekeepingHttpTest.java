package dev.techlabs.staffplatform.identity.data;

import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.*;
import org.junit.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import static org.junit.Assert.*;

public class TimekeepingHttpTest {
  MockWebServer server;HttpAuthBackend backend;
  @Before public void setup()throws Exception{
    server=new MockWebServer();server.start();
    CredentialStore store=new CredentialStore(){public String read(){return "";}public void replace(String value){}public void clear(){}};
    SessionCookieJar jar=new SessionCookieJar(store,server.url("/"));
    Retrofit retrofit=new Retrofit.Builder().baseUrl(server.url("/"))
        .client(new OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false).build())
        .addConverterFactory(GsonConverterFactory.create()).build();
    backend=new HttpAuthBackend(retrofit.create(IdentityApi.class),jar,new FakeAuthBackend.Flags(),retrofit.create(ProtectedApi.class));
  }
  @After public void close()throws Exception{server.shutdown();}
  @Test public void adminReadUsesBearerAndExactRange()throws Exception{
    server.enqueue(new MockResponse().setBody("{\"entries\":[]}"));
    backend.protectedJson("api/staff/timekeeping/entries?from=2026-10-03T14:00:00Z&to=2026-10-04T13:00:00Z&page=0&size=25",
        "api/staff/timekeeping/csrf","Bearer fixture",null,()->true);
    RecordedRequest request=server.takeRequest();assertEquals("GET",request.getMethod());
    assertEquals("/api/staff/timekeeping/entries?from=2026-10-03T14:00:00Z&to=2026-10-04T13:00:00Z&page=0&size=25",request.getPath());
    assertEquals("Bearer fixture",request.getHeader("Authorization"));
  }
  @Test public void clockMutationAndCorrectionUseCsrfAndKeepExplicitNull()throws Exception{
    String csrf="{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"fixture\"}";
    server.enqueue(new MockResponse().setBody(csrf));server.enqueue(new MockResponse().setBody("{}"));
    com.google.gson.JsonObject clock=new com.google.gson.JsonObject();clock.addProperty("staffUserId","00000000-0000-0000-0000-000000000001");
    backend.protectedPost("api/staff/timekeeping/clock-in","api/staff/timekeeping/csrf","Bearer fixture",clock,()->true);
    assertEquals("/api/staff/timekeeping/csrf",server.takeRequest().getPath());
    RecordedRequest post=server.takeRequest();assertEquals("POST",post.getMethod());assertEquals("fixture",post.getHeader("X-CSRF-TOKEN"));
    server.enqueue(new MockResponse().setBody(csrf));server.enqueue(new MockResponse().setBody("{}"));
    com.google.gson.JsonObject correction=new com.google.gson.JsonObject();correction.addProperty("version",4);correction.add("clockOut",com.google.gson.JsonNull.INSTANCE);
    backend.protectedPatch("api/staff/timekeeping/entries/00000000-0000-0000-0000-000000000001","api/staff/timekeeping/csrf","Bearer fixture",correction,()->true);
    server.takeRequest();RecordedRequest patch=server.takeRequest();assertEquals("PATCH",patch.getMethod());
    assertTrue(patch.getBody().readUtf8().contains("\"clockOut\":null"));
  }
  @Test public void revokedBeforeMutationIsNeverSent()throws Exception{
    server.enqueue(new MockResponse().setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"fixture\"}"));
    java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
    assertThrows(java.io.IOException.class,()->backend.protectedPost("api/staff/timekeeping/clock-out",
        "api/staff/timekeeping/csrf","Bearer fixture",new com.google.gson.JsonObject(),()->checks.incrementAndGet()==1));
    assertEquals(1,server.getRequestCount());
  }
  @Test public void auditReadAndCorrectionConflictAreNotRetried()throws Exception{
    String id="00000000-0000-0000-0000-000000000001";
    server.enqueue(new MockResponse().setBody("{\"entries\":[],\"totalElements\":0}"));
    backend.protectedJson("api/staff/timekeeping/entries/"+id+"/audit?page=0&size=25",
        "api/staff/timekeeping/csrf","Bearer fixture",null,()->true);
    assertEquals("/api/staff/timekeeping/entries/"+id+"/audit?page=0&size=25",server.takeRequest().getPath());
    server.enqueue(new MockResponse().setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"fixture\"}"));
    server.enqueue(new MockResponse().setResponseCode(409));
    ApiFailure error=assertThrows(ApiFailure.class,()->backend.protectedPatch("api/staff/timekeeping/entries/"+id,
        "api/staff/timekeeping/csrf","Bearer fixture",new com.google.gson.JsonObject(),()->true));
    assertEquals(409,error.status);assertEquals(3,server.getRequestCount());
  }
  @Test public void invalidatedSessionCannotSendRead()throws Exception{
    assertThrows(java.io.IOException.class,()->backend.protectedJson("api/staff/timekeeping/entries",
        "api/staff/timekeeping/csrf","Bearer fixture",null,()->false));
    assertEquals(0,server.getRequestCount());
  }
}
