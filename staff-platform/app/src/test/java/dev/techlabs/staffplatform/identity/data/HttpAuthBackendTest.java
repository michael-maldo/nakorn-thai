package dev.techlabs.staffplatform.identity.data;

import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.io.IOException;
import java.util.*;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import org.junit.*;
import static org.junit.Assert.*;

public class HttpAuthBackendTest {
  private static final class Storage implements CredentialStore {
    String saved = "";
    public String read() { return saved; }
    public void replace(String value) { saved = value; }
    public void clear() { saved = ""; }
  }
  private final MockWebServer server = new MockWebServer();
  private final Storage storage = new Storage();
  private final FakeAuthBackend.Flags flags = new FakeAuthBackend.Flags();
  private SessionCookieJar jar;
  private HttpAuthBackend backend;
  @Before public void setup() throws IOException {
    server.start();
    jar = new SessionCookieJar(storage, server.url("/"));
    OkHttpClient client = new OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false).build();
    IdentityApi api = new Retrofit.Builder().baseUrl(server.url("/")).client(client)
        .addConverterFactory(GsonConverterFactory.create()).build().create(IdentityApi.class);
    backend = new HttpAuthBackend(api, jar, flags);
  }
  @After public void cleanup() throws IOException { server.shutdown(); }
  private MockResponse csrf() {
    return new MockResponse().setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"test-csrf\"}")
        .addHeader("Set-Cookie", "JSESSIONID=test-csrf-session; Path=/; HttpOnly");
  }
  private String user() {
    return "{\"id\":\"00000000-0000-0000-0000-000000000001\",\"username\":\"test-admin\",\"role\":\"ADMIN\",\"enabled\":true,\"version\":1}";
  }
  private MockResponse session(String cookie) {
    return new MockResponse().setBody("{\"accessToken\":\"fake-access\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"user\":" + user() + "}")
        .addHeader("Set-Cookie", "nakorn_staff_refresh=" + cookie + "; Max-Age=3600; Path=/api/identity; HttpOnly; SameSite=Strict");
  }
  @Test public void loginAndMeUseExistingJsonCsrfCookieAndBearerContracts() throws Exception {
    server.enqueue(csrf()); server.enqueue(session("first")); server.enqueue(new MockResponse().setBody(user()));
    Session s = backend.login("test-admin", "test-password"); backend.me(s.accessToken);
    assertEquals("/api/identity/csrf", server.takeRequest().getPath());
    RecordedRequest login = server.takeRequest();
    assertEquals("/api/identity/login", login.getPath());
    assertEquals("test-csrf", login.getHeader("X-CSRF-TOKEN"));
    assertTrue(login.getHeader("Cookie").contains("JSESSIONID=test-csrf-session"));
    com.google.gson.JsonObject body = com.google.gson.JsonParser.parseString(login.getBody().readUtf8()).getAsJsonObject();
    assertEquals("test-admin", body.get("username").getAsString());
    assertEquals("test-password", body.get("password").getAsString());
    assertEquals("Bearer fake-access", server.takeRequest().getHeader("Authorization"));
    assertTrue(storage.saved.contains("nakorn_staff_refresh=first"));
    assertFalse(storage.saved.contains("JSESSIONID")); assertFalse(storage.saved.contains("fake-access"));
  }
  @Test public void refreshRotatesAndPersistsOnlyRefreshCookie() throws Exception {
    jar.saveFromResponse(server.url("/api/identity/login"), Collections.singletonList(
        Cookie.parse(server.url("/"), "nakorn_staff_refresh=old; Max-Age=3600; Path=/api/identity; HttpOnly")));
    server.enqueue(csrf()); server.enqueue(session("rotated"));
    backend.refresh();
    server.takeRequest(); RecordedRequest request = server.takeRequest();
    assertEquals("/api/identity/refresh", request.getPath());
    assertTrue(request.getHeader("Cookie").contains("nakorn_staff_refresh=old"));
    assertEquals("test-csrf", request.getHeader("X-CSRF-TOKEN"));
    assertTrue(storage.saved.contains("nakorn_staff_refresh=rotated")); assertFalse(flags.uncertain);
    SessionCookieJar restored = new SessionCookieJar(storage, server.url("/"));
    assertTrue(restored.hasRefresh());
    assertTrue(restored.loadForRequest(server.url("/api/identity/refresh")).stream()
        .noneMatch(c -> c.name().equals("JSESSIONID")));
  }
  @Test public void logoutUsesCsrfAndClearsOn204() throws Exception {
    server.enqueue(csrf()); server.enqueue(new MockResponse().setResponseCode(204));
    backend.logout(); server.takeRequest();
    RecordedRequest request = server.takeRequest();
    assertEquals("/api/identity/logout", request.getPath()); assertEquals("POST", request.getMethod());
    assertEquals("test-csrf", request.getHeader("X-CSRF-TOKEN")); assertEquals("", storage.saved);
  }
  @Test public void lostRefreshResponseIsNotAutomaticallyReplayed() throws Exception {
    server.enqueue(csrf()); server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
    assertThrows(IOException.class, () -> backend.refresh());
    assertTrue(flags.uncertain);
    int count = server.getRequestCount();
    assertThrows(IOException.class, () -> backend.refresh());
    assertEquals(count, server.getRequestCount());
  }
  @Test public void rejectedRefresh401IsDefinitiveAndNotUncertain() throws Exception {
    server.enqueue(csrf()); server.enqueue(new MockResponse().setResponseCode(401)
        .addHeader("Set-Cookie", "nakorn_staff_refresh=; Max-Age=0; Path=/api/identity"));
    ApiFailure failure = assertThrows(ApiFailure.class, () -> backend.refresh());
    assertEquals(401, failure.status); assertFalse(flags.uncertain); assertFalse(backend.hasRefresh());
  }
  @Test public void cookiesNeverCrossOrigins() {
    jar.saveFromResponse(server.url("/"), Collections.singletonList(
        Cookie.parse(server.url("/"), "nakorn_staff_refresh=fake; Max-Age=3600; Path=/")));
    assertTrue(jar.loadForRequest(HttpUrl.get("https://other.example/api/identity/refresh")).isEmpty());
  }
  @Test public void productionTransportRejectsCleartextEvenOnLocalhost() {
    assertThrows(IllegalArgumentException.class, () -> new HttpAuthBackend("http://localhost:8080/", storage, flags));
  }
  @Test public void missingOrUnexpectedCsrfContractCannotSendLogin() {
    server.enqueue(new MockResponse().setBody("{\"headerName\":\"Authorization\",\"token\":\"unexpected\"}"));
    assertThrows(IOException.class, () -> backend.login("test-admin", "test-password"));
    assertEquals(1, server.getRequestCount());
  }
}
