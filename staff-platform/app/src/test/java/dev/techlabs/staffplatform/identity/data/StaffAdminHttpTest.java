package dev.techlabs.staffplatform.identity.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.staffadmin.*;
import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import org.junit.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import static org.junit.Assert.*;

public class StaffAdminHttpTest {
  MockWebServer server;HttpAuthBackend backend;
  @Before public void setup()throws Exception{
    server=new MockWebServer();server.start();
    CredentialStore store=new CredentialStore(){public String read(){return "";}public void replace(String s){}public void clear(){}};
    SessionCookieJar jar=new SessionCookieJar(store,server.url("/"));
    Retrofit retrofit=new Retrofit.Builder().baseUrl(server.url("/")).client(new OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false).build())
        .addConverterFactory(GsonConverterFactory.create()).build();
    backend=new HttpAuthBackend(retrofit.create(IdentityApi.class),jar,new FakeAuthBackend.Flags(),retrofit.create(ProtectedApi.class));
  }
  @After public void close()throws Exception{server.shutdown();}
  MockResponse csrf(){return new MockResponse().setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"fixture\"}").addHeader("Set-Cookie","JSESSIONID=fixture; Path=/; HttpOnly");}
  @Test public void listUsesExactIdentityPathAndBearer()throws Exception{
    server.enqueue(new MockResponse().setBody("[]"));assertTrue(StaffAdminApi.decode(backend.protectedArray(StaffAdminApi.PATH,"Bearer fixture",()->true)).isEmpty());
    RecordedRequest request=server.takeRequest();assertEquals("GET",request.getMethod());assertEquals("/api/identity/users",request.getPath());assertEquals("Bearer fixture",request.getHeader("Authorization"));
  }
  @Test public void createAndUpdateUseCsrfAndCorrectMethods()throws Exception{
    String id="00000000-0000-0000-0000-000000000001";JsonObject body=new JsonObject();body.addProperty("role","FOH");
    server.enqueue(csrf());server.enqueue(new MockResponse().setResponseCode(201).setBody("{}"));
    backend.protectedPost(StaffAdminApi.PATH,StaffAdminApi.CSRF,"Bearer fixture",body,()->true);
    assertEquals("/api/identity/csrf",server.takeRequest().getPath());RecordedRequest created=server.takeRequest();
    assertEquals("POST",created.getMethod());assertEquals("/api/identity/users",created.getPath());assertEquals("fixture",created.getHeader("X-CSRF-TOKEN"));
    server.enqueue(csrf());server.enqueue(new MockResponse().setResponseCode(204));
    assertNull(backend.protectedJson(StaffAdminApi.PATH+"/"+id,StaffAdminApi.CSRF,"Bearer fixture",body,()->true));
    server.takeRequest();RecordedRequest update=server.takeRequest();assertEquals("PUT",update.getMethod());assertEquals("/api/identity/users/"+id,update.getPath());assertEquals("Bearer fixture",update.getHeader("Authorization"));
  }
  @Test public void revokedAfterCsrfAndOtherIdentityPathsAreBlocked()throws Exception{
    JsonObject body=new JsonObject();server.enqueue(csrf());AtomicInteger checks=new AtomicInteger();
    assertThrows(java.io.IOException.class,()->backend.protectedPost(StaffAdminApi.PATH,StaffAdminApi.CSRF,"Bearer fixture",body,()->checks.incrementAndGet()==1));
    assertEquals(1,server.getRequestCount());
    assertThrows(java.io.IOException.class,()->backend.protectedPost("api/identity/logout",StaffAdminApi.CSRF,"Bearer fixture",body,()->true));
    assertThrows(java.io.IOException.class,()->backend.protectedArray("api/identity/me","Bearer fixture",()->true));
    assertThrows(java.io.IOException.class,()->backend.protectedJson("api/identity/users",StaffAdminApi.CSRF,"Bearer fixture",body,()->true));assertEquals(1,server.getRequestCount());
  }
  @Test public void malformedAccountRootIsNotAnEmptyList()throws Exception{
    server.enqueue(new MockResponse().setBody("{}"));
    java.io.IOException error=assertThrows(java.io.IOException.class,()->backend.protectedArray(StaffAdminApi.PATH,"Bearer fixture",()->true));
    assertTrue(error.getMessage().contains("Invalid staff accounts"));
  }
  @Test public void conflictAndUnauthorizedResponsesPreserveStatus()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setResponseCode(409));
    ApiFailure error=assertThrows(ApiFailure.class,()->backend.protectedPost(StaffAdminApi.PATH,StaffAdminApi.CSRF,"Bearer fixture",new JsonObject(),()->true));assertEquals(409,error.status);
    server.enqueue(new MockResponse().setResponseCode(401));
    assertEquals(401,assertThrows(ApiFailure.class,()->backend.protectedArray(StaffAdminApi.PATH,"Bearer fixture",()->true)).status);
  }
}
