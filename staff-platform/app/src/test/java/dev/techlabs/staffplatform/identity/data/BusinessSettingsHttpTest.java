package dev.techlabs.staffplatform.identity.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.businesssettings.*;
import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import org.junit.*;
import static org.junit.Assert.*;

public class BusinessSettingsHttpTest {
  private MockWebServer server;
  private HttpAuthBackend backend;
  @Before public void setup() throws Exception {
    server = new MockWebServer(); server.start();
    CredentialStore storage = new CredentialStore() {
      public String read() { return ""; } public void replace(String s) {} public void clear() {}
    };
    SessionCookieJar jar = new SessionCookieJar(storage,server.url("/"));
    Retrofit retrofit = new Retrofit.Builder().baseUrl(server.url("/"))
        .client(new OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false).build())
        .addConverterFactory(GsonConverterFactory.create()).build();
    backend = new HttpAuthBackend(retrofit.create(IdentityApi.class), jar, new FakeAuthBackend.Flags(),
        retrofit.create(ProtectedApi.class));
  }
  @After public void cleanup() throws Exception { server.shutdown(); }
  private MockResponse csrf() {
    return new MockResponse().setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"csrf-fixture\"}")
        .addHeader("Set-Cookie","JSESSIONID=fixture; Path=/; HttpOnly");
  }
  @Test public void settingsPutUsesRestaurantCsrfBearerCookieAndVersion() throws Exception {
    server.enqueue(csrf()); server.enqueue(new MockResponse().setBody("{}"));
    JsonObject body = new JsonObject(); body.addProperty("version",7); body.add("fields",new JsonObject());
    backend.protectedJson(BusinessSettingsApi.PATH+"/SETTINGS",BusinessSettingsApi.CSRF,
        "Bearer fake-token",body,()->true);
    RecordedRequest token = server.takeRequest(), save = server.takeRequest();
    assertEquals("/api/staff/restaurant/csrf",token.getPath());
    assertEquals("Bearer fake-token",token.getHeader("Authorization"));
    assertEquals("PUT",save.getMethod()); assertEquals("/api/staff/restaurant/configuration/SETTINGS",save.getPath());
    assertEquals("Bearer fake-token",save.getHeader("Authorization"));
    assertEquals("csrf-fixture",save.getHeader("X-CSRF-TOKEN"));
    assertTrue(save.getHeader("Cookie").contains("JSESSIONID=fixture"));
    assertEquals(7,JsonParser.parseString(save.getBody().readUtf8()).getAsJsonObject().get("version").getAsLong());
  }
  @Test public void revocationAfterCsrfPreventsPut() throws Exception {
    server.enqueue(csrf()); AtomicInteger checks = new AtomicInteger();
    try {
      backend.protectedJson(BusinessSettingsApi.PATH+"/SETTINGS",BusinessSettingsApi.CSRF,
          "Bearer fake",new JsonObject(),()->checks.incrementAndGet()==1); fail("Must reject");
    } catch (ApiFailure expected) { assertEquals(401,expected.status); }
    assertEquals(1,server.getRequestCount()); assertEquals(2,checks.get());
  }
  @Test public void getUsesExactEndpointWithoutWriteOrCsrf() throws Exception {
    server.enqueue(new MockResponse().setBody("{}"));
    backend.protectedJson(BusinessSettingsApi.PATH,BusinessSettingsApi.CSRF,"Bearer fake",null,()->true);
    RecordedRequest read=server.takeRequest(); assertEquals("GET",read.getMethod());
    assertEquals("/api/staff/restaurant/configuration",read.getPath()); assertEquals(1,server.getRequestCount());
  }
  @Test public void backendValidationMessageIsPreservedWithoutWriteRetry() throws Exception {
    server.enqueue(csrf()); server.enqueue(new MockResponse().setResponseCode(400)
        .setBody("{\"message\":\"Configure SMTP before enabling email notifications\"}"));
    try {
      backend.protectedJson(BusinessSettingsApi.PATH+"/SETTINGS",BusinessSettingsApi.CSRF,"Bearer fake",
          new JsonObject(),()->true); fail("Validation");
    } catch (ApiFailure expected) { assertTrue(expected.getMessage().contains("SMTP")); }
    assertEquals(2,server.getRequestCount());
  }
}
