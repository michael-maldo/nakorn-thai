package dev.techlabs.staffplatform.identity.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.paypal.*;
import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import org.junit.*;
import static org.junit.Assert.*;

public class PayPalSettingsHttpTest {
  private MockWebServer server;private HttpAuthBackend backend;
  @Before public void setup() throws Exception{
    server=new MockWebServer();server.start();
    CredentialStore storage=new CredentialStore(){public String read(){return "";}public void replace(String v){}public void clear(){}};
    SessionCookieJar jar=new SessionCookieJar(storage,server.url("/"));
    Retrofit retrofit=new Retrofit.Builder().baseUrl(server.url("/"))
        .client(new OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false).build())
        .addConverterFactory(GsonConverterFactory.create()).build();
    backend=new HttpAuthBackend(retrofit.create(IdentityApi.class),jar,new FakeAuthBackend.Flags(),retrofit.create(ProtectedApi.class));
  }
  @After public void cleanup() throws Exception{server.shutdown();}
  private MockResponse csrf(){return new MockResponse().setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"csrf-fixture\"}")
      .addHeader("Set-Cookie","JSESSIONID=fixture; Path=/; HttpOnly");}
  @Test public void diagnosticPostsSavedVersionWithCsrfAndBearer() throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setBody("{}"));
    JsonObject body=new JsonObject();body.addProperty("version",4);
    backend.protectedPost(PayPalSettingsApi.PATH+"/PAYPAL/test",PayPalSettingsApi.CSRF,"Bearer fixture",body,()->true);
    RecordedRequest csrf=server.takeRequest(),test=server.takeRequest();
    assertEquals("/api/staff/restaurant/csrf",csrf.getPath());
    assertEquals("POST",test.getMethod());assertEquals("/api/staff/restaurant/configuration/PAYPAL/test",test.getPath());
    assertEquals("Bearer fixture",test.getHeader("Authorization"));assertEquals("csrf-fixture",test.getHeader("X-CSRF-TOKEN"));
    assertTrue(test.getHeader("Cookie").contains("JSESSIONID=fixture"));
    assertEquals(1,JsonParser.parseString(test.getBody().readUtf8()).getAsJsonObject().size());
  }
  @Test public void replacementUsesOnlyBackendPayPalPut() throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setBody(PayPalFixtures.response().toString()));
    backend.protectedJson(PayPalSettingsApi.PATH+"/PAYPAL",PayPalSettingsApi.CSRF,"Bearer fixture",
        PayPalSettingsApi.update(4,"sandbox","fixture-client","fixture-replacement".toCharArray(),false),()->true);
    server.takeRequest();RecordedRequest put=server.takeRequest();
    assertEquals("PUT",put.getMethod());assertEquals("/api/staff/restaurant/configuration/PAYPAL",put.getPath());
    JsonObject body=JsonParser.parseString(put.getBody().readUtf8()).getAsJsonObject();
    assertTrue(body.getAsJsonObject("secrets").has("clientSecret"));assertEquals(4,body.get("version").getAsLong());
    assertEquals(2,server.getRequestCount());
  }
  @Test public void revocationAfterCsrfPreventsDiagnostic() throws Exception{
    server.enqueue(csrf());AtomicInteger checks=new AtomicInteger();
    try{backend.protectedPost(PayPalSettingsApi.PATH+"/PAYPAL/test",PayPalSettingsApi.CSRF,"Bearer fixture",
        new JsonObject(),()->checks.incrementAndGet()==1);fail("Must deny");}catch(ApiFailure expected){assertEquals(401,expected.status);}
    assertEquals(1,server.getRequestCount());
  }
  @Test public void failedSecretWriteIsNotRetried() throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
    try{backend.protectedJson(PayPalSettingsApi.PATH+"/PAYPAL",PayPalSettingsApi.CSRF,"Bearer fixture",
        PayPalSettingsApi.update(4,"sandbox","fixture-id","fixture-replacement".toCharArray(),false),()->true);
      fail("Lost response");}catch(java.io.IOException expected){}
    assertEquals(2,server.getRequestCount());
  }
}
