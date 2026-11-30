package dev.techlabs.staffplatform.identity.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.homepage.HomePageApi;
import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import org.junit.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import static org.junit.Assert.*;

public class HomePageHttpTest {
  MockWebServer server;HttpAuthBackend backend;
  static final String RESPONSE="{\"version\":3,\"collectionIds\":[],\"collections\":[]}";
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
  @Test public void readUsesExistingEndpointAndBearer()throws Exception{
    server.enqueue(new MockResponse().setBody(RESPONSE));
    assertEquals(3,HomePageApi.decode(backend.protectedJson(HomePageApi.PATH,HomePageApi.CSRF,"Bearer fixture",null,()->true)).version);
    RecordedRequest request=server.takeRequest();assertEquals("GET",request.getMethod());assertEquals("/api/staff/menu/homepage",request.getPath());assertEquals("Bearer fixture",request.getHeader("Authorization"));
  }
  @Test public void putUsesFreshCsrfCookieBearerAndExactPayload()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setBody(RESPONSE));
    JsonObject body=JsonParser.parseString("{\"version\":3,\"collectionIds\":[]}").getAsJsonObject();
    backend.protectedJson(HomePageApi.PATH,HomePageApi.CSRF,"Bearer fixture",body,()->true);
    RecordedRequest token=server.takeRequest(),write=server.takeRequest();
    assertEquals("/api/staff/menu/csrf",token.getPath());assertEquals("PUT",write.getMethod());assertEquals("/api/staff/menu/homepage",write.getPath());
    assertEquals("fixture",write.getHeader("X-CSRF-TOKEN"));assertTrue(write.getHeader("Cookie").contains("JSESSIONID=fixture"));
    assertEquals("Bearer fixture",write.getHeader("Authorization"));assertEquals(body,JsonParser.parseString(write.getBody().readUtf8()));
  }
  @Test public void revokedBeforeOrAfterCsrfNeverWrites()throws Exception{
    JsonObject body=new JsonObject();
    assertThrows(IOException.class,()->backend.protectedJson(HomePageApi.PATH,HomePageApi.CSRF,"Bearer fixture",body,()->false));assertEquals(0,server.getRequestCount());
    server.enqueue(csrf());AtomicInteger checks=new AtomicInteger();
    assertThrows(IOException.class,()->backend.protectedJson(HomePageApi.PATH,HomePageApi.CSRF,"Bearer fixture",body,()->checks.incrementAndGet()==1));
    assertEquals(1,server.getRequestCount());assertEquals("/api/staff/menu/csrf",server.takeRequest().getPath());
  }
  @Test public void conflictAndMalformedResponseAreNotTreatedAsEmpty()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setResponseCode(409));
    ApiFailure failure=assertThrows(ApiFailure.class,()->backend.protectedJson(HomePageApi.PATH,HomePageApi.CSRF,"Bearer fixture",new JsonObject(),()->true));assertEquals(409,failure.status);
    server.enqueue(new MockResponse().setBody("{\"collectionIds\":[]}"));
    assertThrows(IOException.class,()->HomePageApi.decode(backend.protectedJson(HomePageApi.PATH,HomePageApi.CSRF,"Bearer fixture",null,()->true)));
  }
}
