package dev.techlabs.staffplatform.identity.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.techlabs.staffplatform.ordering.data.ApiOrderRepository;
import dev.techlabs.staffplatform.ordering.data.OrderSession;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.HttpUrl;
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
  @After public void close() throws Exception {
    if (sessions != null) sessions.close();
    server.shutdown();
  }

  private SessionManager sessions;

  private ApiOrderRepository repository() throws Exception {
    var identityFixture = new FakeAuthBackend();
    identityFixture.refreshPresent = true;
    var auth = new AuthBackend() {
      public Session login(String username, String password) throws IOException {
        return identityFixture.login(username, password);
      }
      public Session refresh() throws IOException { return identityFixture.refresh(); }
      public Session.User me(String token) throws IOException { return identityFixture.me(token); }
      public void logout() throws IOException { identityFixture.logout(); }
      public boolean hasRefresh() { return identityFixture.hasRefresh(); }
      public void clearCredentials() { identityFixture.clearCredentials(); }
      public com.google.gson.JsonArray protectedArray(String path, String bearer,
          BooleanSupplier allowed) throws IOException {
        return backend.protectedArray(path, bearer, allowed);
      }
      public JsonObject protectedJson(String path, String csrfPath, String bearer,
          JsonObject body, BooleanSupplier allowed) throws IOException {
        return backend.protectedJson(path, csrfPath, bearer, body, allowed);
      }
    };
    sessions = new SessionManager(() -> auth, new FakeAuthBackend.Flags());
    awaitAdmin(sessions, null);
    return new ApiOrderRepository(sessions, new OrderSession(sessions));
  }

  private static void awaitAdmin(SessionManager manager, String password) throws Exception {
    var authenticated = new java.util.concurrent.CountDownLatch(1);
    var loginReady = new java.util.concurrent.CountDownLatch(1);
    try (var listener = manager.observe(() -> {
      if (manager.isAdmin()) authenticated.countDown();
      if (manager.state().status == SessionManager.Status.LOGIN_REQUIRED && !manager.state().busy)
        loginReady.countDown();
    })) {
      manager.start();
      if (password != null) {
        assertTrue("Isolated login did not initialize",
            loginReady.await(5, java.util.concurrent.TimeUnit.SECONDS));
        manager.login("stage4admin", password);
      }
      assertTrue("Admin session did not authenticate: " + manager.state().status,
          authenticated.await(5, java.util.concurrent.TimeUnit.SECONDS));
    }
  }

  private static JsonObject fixture() throws IOException {
    try (var data = OrdersHttpTest.class.getResourceAsStream("/stage4-order.json");
         var reader = new InputStreamReader(data, StandardCharsets.UTF_8)) {
      return JsonParser.parseReader(reader).getAsJsonObject();
    }
  }

  private static JsonObject combo(JsonObject order) {
    return order.getAsJsonArray("comboLines").get(0).getAsJsonObject();
  }

  private static JsonObject component(JsonObject order) {
    return combo(order).getAsJsonArray("components").get(0).getAsJsonObject();
  }

  private static JsonObject option(JsonObject order) {
    return component(order).getAsJsonArray("options").get(0).getAsJsonObject();
  }

  @Test public void repositoryReadsLegacyQueueAndMixedOrderDetail() throws Exception {
    var orders = repository();
    var legacy = fixture();
    legacy.remove("comboLines");
    server.enqueue(new MockResponse().setBody("[" + legacy + "]"));
    var ordinary = orders.load().get(0);
    assertTrue(ordinary.comboLines().isEmpty());
    assertEquals("Pad Thai", ordinary.items.get(0).dishName);

    server.enqueue(new MockResponse().setBody(fixture().toString()));
    var mixed = orders.detail(ID);
    assertEquals("Family Dinner Combo", mixed.comboLines().get(0).name);
    assertEquals(4, mixed.comboLines().get(0).components().get(0).quantity);
    assertEquals(8, mixed.comboLines().get(0).components().get(0).options().get(0).quantity);
    assertEquals(1, mixed.items.size());
    assertEquals("/api/staff/foh/orders?history=false", server.takeRequest().getPath());
    assertEquals("/api/staff/orders/" + ID, server.takeRequest().getPath());
  }

  @Test public void repositoryReadsOrdersFromIsolatedSpringBoot() throws Exception {
    var password = System.getenv("STAGE4_LIVE_TEST_PASSWORD");
    Assume.assumeTrue("Requires the disposable Stage 4 Spring Boot fixtures", password != null);
    var origin = HttpUrl.get("http://127.0.0.1:18444/");
    var flags = new FakeAuthBackend.Flags();
    var cookieJar = new SessionCookieJar(new CredentialStore() {
      private String cookie = "";
      public String read() { return cookie; }
      public void replace(String value) { cookie = value; }
      public void clear() { cookie = ""; }
    }, origin);
    var retrofit = new Retrofit.Builder().baseUrl(origin)
        .client(new OkHttpClient.Builder().cookieJar(cookieJar).retryOnConnectionFailure(false)
            .followRedirects(false).build())
        .addConverterFactory(GsonConverterFactory.create()).build();
    var liveBackend = new HttpAuthBackend(retrofit.create(IdentityApi.class), cookieJar,
        flags, retrofit.create(ProtectedApi.class));
    sessions = new SessionManager(() -> liveBackend, flags);
    awaitAdmin(sessions, password);
    var repository = new ApiOrderRepository(sessions, new OrderSession(sessions));
    var queue = repository.load();
    assertEquals(4, queue.size());
    long[] totals = {1829, 8039, 16077, 18941};
    long[] surcharges = {239, 1049, 2097, 2471};
    var gson = new com.google.gson.Gson();
    for (int i = 1; i <= totals.length; i++) {
      String id = String.format(java.util.Locale.ROOT, "%08x-0000-4000-8000-000000000001", i);
      var fromQueue = queue.stream().filter(order -> id.equals(order.id)).findFirst().orElseThrow();
      var detail = repository.detail(id);
      assertEquals(gson.toJsonTree(fromQueue), gson.toJsonTree(detail));
      assertEquals(totals[i - 1], detail.totalMinor);
      assertEquals(Long.valueOf(surcharges[i - 1]), detail.financialSnapshot.holidaySurchargeMinor);
      assertEquals(Long.valueOf(totals[i - 1] - surcharges[i - 1]), detail.subtotalMinor);
      assertEquals(i == 1 || i == 4 ? 1 : 0, detail.items.size());
      assertEquals(i == 1 ? 0 : i == 4 ? 2 : 1, detail.comboLines().size());
      assertEquals(i == 4 ? "PAYPAL" : "PAY_AT_RESTAURANT", detail.paymentMethod);
      assertEquals(i == 4 ? "PAID" : "PAYMENT_DUE", detail.paymentStatus);
      if (i == 1 || i == 4) assertEquals("Vegetable", detail.items.get(0).variationName);
      if (i > 1) {
        var family = detail.comboLines().stream()
            .filter(combo -> "Stage 4 Family Combo".equals(combo.name)).findFirst().orElseThrow();
        var component = family.components().get(0);
        assertEquals(i == 2 ? 1 : 2, family.quantity);
        assertEquals(i == 2 ? 2 : 4, component.quantity);
        assertEquals("Chicken", component.variationName);
        assertEquals("Sauce separately", component.options().get(0).name);
        assertEquals(component.quantity, component.options().get(0).quantity);
      }
      if (i == 4) {
        assertEquals("STAGE4-TEST-CAPTURE", detail.paymentReference);
        assertTrue(detail.comboLines().stream().anyMatch(combo -> "Stage 4 Rice Combo".equals(combo.name)));
        var kitchen = dev.techlabs.staffplatform.ordering.ui.OrderPresentation.detail(detail, "BOH");
        assertTrue(kitchen.contains("4 × Stage 4 Pad Thai · Chicken"));
        assertFalse(kitchen.contains("$"));
      }
    }
  }

  @Test public void repositoryRejectsMalformedPreparationSnapshots() throws Exception {
    var orders = repository();
    rejects(orders, order -> combo(order).addProperty("comboId", "not-a-uuid"));
    rejects(orders, order -> component(order).addProperty("variationId", "1-1-1-1-1"));
    rejects(orders, order -> option(order).remove("optionId"));
    rejects(orders, order -> combo(order).addProperty("quantity", 0));
    rejects(orders, order -> component(order).addProperty("quantityPerCombo", -1));
    rejects(orders, order -> option(order).addProperty("quantityPerComponent", 1.5));
    rejects(orders, order -> component(order).addProperty("quantity", 5));
    rejects(orders, order -> option(order).addProperty("quantity", 9));
    rejects(orders, order -> combo(order).addProperty("quantity", Integer.MAX_VALUE));
    rejects(orders, order -> option(order).addProperty("quantityPerComponent", Integer.MAX_VALUE));
    rejects(orders, order -> combo(order).remove("components"));
    rejects(orders, order -> component(order).remove("options"));
    rejects(orders, order -> component(order).add("options", new JsonObject()));
    rejects(orders, order -> component(order).remove("variationName"));
    rejects(orders, order -> option(order).addProperty("name", " "));
    rejects(orders, order -> option(order).addProperty("groupName", 42));
    rejects(orders, order -> combo(order).remove("lineTotalMinor"));
  }

  private void rejects(ApiOrderRepository orders, Consumer<JsonObject> corrupt) throws Exception {
    var order = fixture();
    corrupt.accept(order);
    server.enqueue(new MockResponse().setBody("[" + order + "]"));
    var failure = assertThrows(IOException.class, orders::load);
    assertEquals("Invalid order snapshot.", failure.getMessage());
  }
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
