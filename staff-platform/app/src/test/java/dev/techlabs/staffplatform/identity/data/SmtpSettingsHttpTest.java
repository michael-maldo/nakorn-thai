package dev.techlabs.staffplatform.identity.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.smtpsettings.*;
import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import org.junit.*;
import static org.junit.Assert.*;

public class SmtpSettingsHttpTest{
  private MockWebServer server;private HttpAuthBackend backend;
  @Before public void setup()throws Exception{
    server=new MockWebServer();server.start();
    CredentialStore storage=new CredentialStore(){public String read(){return "";}public void replace(String s){}public void clear(){}};
    SessionCookieJar jar=new SessionCookieJar(storage,server.url("/"));
    Retrofit retrofit=new Retrofit.Builder().baseUrl(server.url("/")).client(new OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false).build())
        .addConverterFactory(GsonConverterFactory.create()).build();
    backend=new HttpAuthBackend(retrofit.create(IdentityApi.class),jar,new FakeAuthBackend.Flags(),retrofit.create(ProtectedApi.class));
  }
  @After public void cleanup()throws Exception{server.shutdown();}
  private MockResponse csrf(){return new MockResponse().setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"fixture-csrf\"}").addHeader("Set-Cookie","JSESSIONID=fixture; Path=/; HttpOnly");}
  @Test public void getUsesExistingConfigurationEndpoint()throws Exception{
    server.enqueue(new MockResponse().setBody(SmtpFixtures.response().toString()));
    SmtpSettingsApi.decode(backend.protectedJson(SmtpSettingsApi.PATH,SmtpSettingsApi.CSRF,"Bearer fixture",null,()->true));
    RecordedRequest read=server.takeRequest();assertEquals("GET",read.getMethod());assertEquals("/api/staff/restaurant/configuration",read.getPath());assertEquals("Bearer fixture",read.getHeader("Authorization"));
  }
  @Test public void smtpPutUsesVersionedFieldsSecretsAndCsrf()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setBody(SmtpFixtures.response().toString()));
    backend.protectedJson(SmtpSettingsApi.PATH+"/SMTP",SmtpSettingsApi.CSRF,"Bearer fixture",SmtpSettingsApi.update(7,SmtpFixtures.fields(),"fixture-replacement".toCharArray(),false),()->true);
    assertEquals("/api/staff/restaurant/csrf",server.takeRequest().getPath());RecordedRequest write=server.takeRequest();
    assertEquals("PUT",write.getMethod());assertEquals("/api/staff/restaurant/configuration/SMTP",write.getPath());
    assertEquals("fixture-csrf",write.getHeader("X-CSRF-TOKEN"));assertTrue(write.getHeader("Cookie").contains("JSESSIONID=fixture"));
    JsonObject body=JsonParser.parseString(write.getBody().readUtf8()).getAsJsonObject();
    assertEquals(5,body.getAsJsonObject("fields").size());assertEquals(7,body.get("version").getAsLong());assertTrue(body.getAsJsonObject("secrets").has("password"));
  }
  @Test public void connectionPostSendsOnlySavedVersion()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setBody("{}"));JsonObject body=new JsonObject();body.addProperty("version",7);
    backend.protectedPost(SmtpSettingsApi.PATH+"/SMTP/test",SmtpSettingsApi.CSRF,"Bearer fixture",body,()->true);
    server.takeRequest();RecordedRequest test=server.takeRequest();assertEquals("POST",test.getMethod());assertEquals("/api/staff/restaurant/configuration/SMTP/test",test.getPath());
    assertEquals(1,JsonParser.parseString(test.getBody().readUtf8()).getAsJsonObject().size());
  }
  @Test public void emailPostSendsOnlyVersionAndConfirmedRecipient()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setBody("{}"));JsonObject body=new JsonObject();body.addProperty("version",7);body.addProperty("recipient","test@example.test");
    backend.protectedPost(SmtpSettingsApi.PATH+"/SMTP/test-email",SmtpSettingsApi.CSRF,"Bearer fixture",body,()->true);
    server.takeRequest();RecordedRequest test=server.takeRequest();assertEquals("/api/staff/restaurant/configuration/SMTP/test-email",test.getPath());
    assertEquals("Bearer fixture",test.getHeader("Authorization"));assertEquals("fixture-csrf",test.getHeader("X-CSRF-TOKEN"));
    JsonObject sent=JsonParser.parseString(test.getBody().readUtf8()).getAsJsonObject();assertEquals(2,sent.size());assertEquals("test@example.test",sent.get("recipient").getAsString());
  }
  @Test public void revocationAfterCsrfPreventsEmailPost()throws Exception{
    server.enqueue(csrf());AtomicInteger checks=new AtomicInteger();
    try{backend.protectedPost(SmtpSettingsApi.PATH+"/SMTP/test-email",SmtpSettingsApi.CSRF,"Bearer fixture",new JsonObject(),()->checks.incrementAndGet()==1);fail("Denied");}
    catch(ApiFailure expected){assertEquals(401,expected.status);}assertEquals(1,server.getRequestCount());
  }
  @Test public void uncertainPasswordWriteIsNotReplayed()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
    try{backend.protectedJson(SmtpSettingsApi.PATH+"/SMTP",SmtpSettingsApi.CSRF,"Bearer fixture",SmtpSettingsApi.update(7,SmtpFixtures.fields(),"fixture-only".toCharArray(),false),()->true);fail("Lost response");}
    catch(java.io.IOException expected){}assertEquals(2,server.getRequestCount());
  }
}
