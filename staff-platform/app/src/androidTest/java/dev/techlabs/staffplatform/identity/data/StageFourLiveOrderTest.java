package dev.techlabs.staffplatform.identity.data;

import static org.junit.Assert.*;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.BuildConfig;
import dev.techlabs.staffplatform.ordering.data.ApiOrderRepository;
import dev.techlabs.staffplatform.ordering.data.OrderSession;
import dev.techlabs.staffplatform.shared.network.SessionCookieJar;
import dev.techlabs.staffplatform.shared.network.ProtectedApi;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.io.ByteArrayInputStream;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Opt-in tablet check against the disposable HTTPS endpoint exposed by ADB reverse. */
@RunWith(AndroidJUnit4.class)
public class StageFourLiveOrderTest {
  @Test public void readsQueueAndHistoricalDetailFromIsolatedBackend() throws Exception {
    var arguments = InstrumentationRegistry.getArguments();
    var certificate = arguments.getString("stageFourLiveCertificate");
    var password = arguments.getString("stageFourLivePassword");
    Assume.assumeTrue("Requires the isolated backend and its test certificate",
        certificate != null && password != null);
    assertEquals("dev.techlabs.staffplatform.stage4acceptance",
        InstrumentationRegistry.getInstrumentation().getTargetContext().getPackageName());
    assertEquals("https://127.0.0.1:18443/", BuildConfig.API_BASE_URL);
    var origin = HttpUrl.get(BuildConfig.API_BASE_URL);
    var trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
    trustStore.load(null);
    var localCertificate = CertificateFactory.getInstance("X.509").generateCertificate(
        new ByteArrayInputStream(Base64.getDecoder().decode(certificate)));
    trustStore.setCertificateEntry("stage4", localCertificate);
    var managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    managers.init(trustStore);
    var trust = (X509TrustManager) managers.getTrustManagers()[0];
    var tls = SSLContext.getInstance("TLS");
    tls.init(null, new javax.net.ssl.TrustManager[]{trust}, null);

    var flags = new FakeAuthBackend.Flags();
    var cookies = new SessionCookieJar(new CredentialStore() {
      private String cookie = "";
      public String read() { return cookie; }
      public void replace(String value) { cookie = value; }
      public void clear() { cookie = ""; }
    }, origin);
    var retrofit = new Retrofit.Builder().baseUrl(origin)
        .client(new OkHttpClient.Builder().sslSocketFactory(tls.getSocketFactory(), trust)
            .cookieJar(cookies).followRedirects(false).retryOnConnectionFailure(false).build())
        .addConverterFactory(GsonConverterFactory.create()).build();
    var backend = new HttpAuthBackend(retrofit.create(IdentityApi.class), cookies, flags,
        retrofit.create(ProtectedApi.class));
    try (var sessions = new SessionManager(() -> backend, flags)) {
      var ready = new CountDownLatch(1);
      var signedIn = new CountDownLatch(1);
      try (var listener = sessions.observe(() -> {
        if (sessions.state().status == SessionManager.Status.LOGIN_REQUIRED && !sessions.state().busy)
          ready.countDown();
        if (sessions.isAdmin()) signedIn.countDown();
      })) {
        sessions.start();
        assertTrue("Session did not initialize", ready.await(10, TimeUnit.SECONDS));
        sessions.login("stage4admin", password);
        assertTrue("Synthetic login did not complete: " + sessions.state().status,
            signedIn.await(15, TimeUnit.SECONDS));
      }

      var repository = new ApiOrderRepository(sessions, new OrderSession(sessions));
      var queue = repository.load();
      assertEquals(4, queue.size());
      var gson = new com.google.gson.Gson();
      for (var queued : queue)
        assertEquals(gson.toJsonTree(queued), gson.toJsonTree(repository.detail(queued.id)));
      var paid = repository.detail("00000004-0000-4000-8000-000000000001");
      assertEquals("PAID", paid.paymentStatus);
      assertEquals("STAGE4-TEST-CAPTURE", paid.paymentReference);
      assertEquals(18941, paid.totalMinor);
      assertEquals(Long.valueOf(2471), paid.financialSnapshot.holidaySurchargeMinor);
      assertEquals("Vegetable", paid.items.get(0).variationName);
      assertEquals(2, paid.comboLines().size());
      var family = paid.comboLines().stream()
          .filter(combo -> "Stage 4 Family Combo".equals(combo.name)).findFirst().orElseThrow();
      assertTrue(paid.comboLines().stream().anyMatch(combo -> "Stage 4 Rice Combo".equals(combo.name)));
      assertEquals(2, family.quantity);
      var padThai = family.components().get(0);
      assertEquals("Chicken", padThai.variationName);
      assertEquals(4, padThai.quantity);
      assertEquals("Sauce separately", padThai.options().get(0).name);
      assertEquals(4, padThai.options().get(0).quantity);
    }
  }
}
