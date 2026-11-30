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

public class OrdersHttpTest {
  private static final String ID = "00000000-0000-0000-0000-000000000001";
  private static final String CSRF = "api/staff/orders/csrf";
  MockWebServer server; HttpAuthBackend backend;
  @Before public void setup() throws Exception {
    server = new MockWebServer(); server.start();
    CredentialStore store = new CredentialStore() {
      public String read() { return ""; } public void replace(String value) {} public void clear() {}
    };
    SessionCookieJar jar = new SessionCookieJar(store, server.url("/"));
    Retrofit retrofit = new Retrofit.Builder().baseUrl(server.url("/"))
        .client(new OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false).build())
        .addConverterFactory(GsonConverterFactory.create()).build();
    backend = new HttpAuthBackend(retrofit.create(IdentityApi.class), jar,
        new FakeAuthBackend.Flags(), retrofit.create(ProtectedApi.class));
  }
  @After public void close() throws Exception { server.shutdown(); }
  MockResponse csrf() { return new MockResponse()
      .setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"fixture\"}"); }
  @Test public void queueAndTransitionUseExpectedPathsAndSecurityHeaders() throws Exception {
    server.enqueue(new MockResponse().setBody("[]"));
    assertEquals(0, backend.protectedArray("api/staff/foh/orders?history=false", "Bearer fixture", () -> true).size());
    RecordedRequest get = server.takeRequest();
    assertEquals("/api/staff/foh/orders?history=false", get.getPath());
    assertEquals("Bearer fixture", get.getHeader("Authorization"));
    JsonObject body = new JsonObject(); body.addProperty("version", 7); body.addProperty("status", "READY");
    server.enqueue(csrf()); server.enqueue(new MockResponse().setResponseCode(204));
    backend.protectedPatch("api/staff/orders/" + ID + "/status", CSRF, "Bearer fixture", body, () -> true);
    assertEquals("/api/staff/orders/csrf", server.takeRequest().getPath());
    RecordedRequest patch = server.takeRequest();
    assertEquals("PATCH", patch.getMethod()); assertEquals("/api/staff/orders/" + ID + "/status", patch.getPath());
    assertEquals("Bearer fixture", patch.getHeader("Authorization")); assertEquals("fixture", patch.getHeader("X-CSRF-TOKEN"));
    assertTrue(patch.getBody().readUtf8().contains("\"version\":7"));
  }
  @Test public void revocationAfterCsrfPreventsMutationAndConflictIsPreserved() throws Exception {
    JsonObject body = new JsonObject(); AtomicInteger checks = new AtomicInteger();
    server.enqueue(csrf());
    assertThrows(java.io.IOException.class, () -> backend.protectedPatch(
        "api/staff/orders/" + ID + "/status", CSRF, "Bearer fixture", body, () -> checks.incrementAndGet() == 1));
    assertEquals(1, server.getRequestCount());
    server.enqueue(csrf()); server.enqueue(new MockResponse().setResponseCode(409));
    ApiFailure conflict = assertThrows(ApiFailure.class, () -> backend.protectedPatch(
        "api/staff/orders/" + ID + "/status", CSRF, "Bearer fixture", body, () -> true));
    assertEquals(409, conflict.status); assertEquals(3, server.getRequestCount());
  }
  @Test public void rejectedPathAndNetworkFailureAreNotReplayed() throws Exception {
    assertThrows(java.io.IOException.class, () -> backend.protectedPatch(
        "api/staff/orders/not-an-id/status", CSRF, "Bearer fixture", new JsonObject(), () -> true));
    assertEquals(0, server.getRequestCount());
    server.enqueue(csrf()); server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START));
    assertThrows(java.io.IOException.class, () -> backend.protectedPatch(
        "api/staff/orders/" + ID + "/status", CSRF, "Bearer fixture", new JsonObject(), () -> true));
    assertEquals(2, server.getRequestCount());
  }
}
