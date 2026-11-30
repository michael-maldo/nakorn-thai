package dev.techlabs.staffplatform.auth;

import android.content.*;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import dev.techlabs.staffplatform.printing.auth.*;
import dev.techlabs.staffplatform.printing.ui.PrinterManagementViewModel;
import dev.techlabs.staffplatform.shared.security.KeystoreCredentialStore;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AuthenticationUiTest {
  private TestStaffApplication app;
  @Before public void setup() {
    app = (TestStaffApplication) InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    assertTrue("Wake the device before UI tests", context.getSystemService(android.os.PowerManager.class).isInteractive());
    assertFalse("Unlock the device before UI tests", context.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked());
    app.reset(false); await(() -> !app.sessions().state().busy);
  }
  @After public void restoreFixture() { app.reset(true); }
  private void login() {
    onView(withId(R.id.loginUsername)).perform(replaceText("test-admin"));
    onView(withId(R.id.loginPassword)).perform(replaceText("test-password"));
    onView(withId(R.id.loginButton)).perform(scrollTo(), click());
    await(() -> !app.sessions().state().busy);
  }
  @Test public void unauthenticatedCannotCreateProtectedFragments() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
      scenario.onActivity(a -> {
        new ViewModelProvider(a).get(MainViewModel.class).selectNavigation("settings.printer");
        a.getSupportFragmentManager().executePendingTransactions();
        assertNull(a.getSupportFragmentManager().findFragmentById(R.id.mainContent));
        assertEquals(android.view.View.GONE, a.findViewById(R.id.staffShell).getVisibility());
      });
    }
  }
  @Test public void adminLoginShowsFullNavigationAndPrinterAuthorization() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      login(); assertTrue(app.sessions().isAdmin());
      onView(withContentDescription("Dashboard")).check(matches(isDisplayed()));
      onView(withContentDescription("Settings")).perform(scrollTo(), click());
      onView(withContentDescription("Printer")).perform(scrollTo(), click());
      onView(withId(R.id.printerScroll)).check(matches(isDisplayed()));
      SessionPrinterAuthorization authorization = new SessionPrinterAuthorization(app.sessions());
      for (PrinterAuthorization.Operation op : PrinterAuthorization.Operation.values()) assertNotNull(authorization.sessionKey(op));
      scenario.recreate();
      onView(withId(R.id.printerScroll)).check(matches(isDisplayed()));
    }
  }
  @Test public void invalidCredentialsShowErrorAndNoContent() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      onView(withId(R.id.loginUsername)).perform(replaceText("test-admin"));
      onView(withId(R.id.loginPassword)).perform(replaceText("incorrect"));
      onView(withId(R.id.loginButton)).perform(scrollTo(), click());
      await(() -> !app.sessions().state().busy);
      onView(withId(R.id.loginMessage)).check(matches(withText("Invalid username or password.")));
      onView(withId(R.id.loginPassword)).check(matches(withText("")));
      assertFalse(app.sessions().isAdmin());
    }
  }
  @Test public void authenticatedNonAdminIsRejected() {
    app.backend.role = "FOH";
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      login(); assertFalse(app.sessions().isAdmin());
      onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
      onView(withId(R.id.loginMessage)).check(matches(withText("An authenticated ADMIN account is required.")));
    }
  }
  @Test public void networkFailureDoesNotGrantAccess() {
    app.backend.offline = true;
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      login(); assertFalse(app.sessions().isAdmin());
      onView(withId(R.id.loginMessage)).check(matches(withText(org.hamcrest.Matchers.containsString("unavailable"))));
      onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
    }
  }
  @Test public void logoutRemovesProtectedContentAndResetsNavigation() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      login();
      onView(withContentDescription("Settings")).perform(scrollTo(), click());
      onView(withContentDescription("Printer")).perform(scrollTo(), click());
      AtomicReference<PrinterManagementViewModel> printer = new AtomicReference<>();
      scenario.onActivity(a -> printer.set(new ViewModelProvider(a).get(PrinterManagementViewModel.class)));
      onView(withId(R.id.logoutButton)).perform(click());
      await(() -> !app.sessions().state().busy);
      onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
      scenario.onActivity(a -> {
        a.getSupportFragmentManager().executePendingTransactions();
        assertNull(a.getSupportFragmentManager().findFragmentById(R.id.mainContent));
        MainViewModel shell = new ViewModelProvider(a).get(MainViewModel.class);
        assertEquals("dashboard", shell.getSelectedNavigation().getValue());
        assertTrue(shell.getExpandedMenus().getValue().isEmpty());
        assertFalse(printer.get().available());
      });
      scenario.recreate();
      onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
      login(); onView(withContentDescription("Dashboard")).check(matches(isSelected()));
    }
  }
  @Test public void passwordIsNotRestoredAfterRecreation() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      onView(withId(R.id.loginUsername)).perform(replaceText("test-admin"));
      onView(withId(R.id.loginPassword)).perform(replaceText("test-password"));
      scenario.recreate();
      onView(withId(R.id.loginPassword)).check(matches(withText("")));
    }
  }
  @Test public void inFlightLoginSurvivesRecreationWithoutSavingPassword() throws Exception {
    app.backend.loginEntered = new CountDownLatch(1); app.backend.releaseLogin = new CountDownLatch(1);
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      onView(withId(R.id.loginUsername)).perform(replaceText("test-admin"));
      onView(withId(R.id.loginPassword)).perform(replaceText("test-password"));
      onView(withId(R.id.loginButton)).perform(scrollTo(), click());
      assertTrue(app.backend.loginEntered.await(2, TimeUnit.SECONDS));
      scenario.recreate();
      onView(withId(R.id.loginPassword)).check(matches(withText("")));
      app.backend.releaseLogin.countDown(); await(() -> !app.sessions().state().busy);
      onView(withContentDescription("Dashboard")).check(matches(isDisplayed()));
    } finally { app.backend.releaseLogin.countDown(); }
  }
  @Test public void refreshCredentialIsEncryptedInPrivateStorage() {
    Context original = InstrumentationRegistry.getInstrumentation().getTargetContext();
    SharedPreferences isolated = original.getSharedPreferences("test-auth-" + java.util.UUID.randomUUID(), Context.MODE_PRIVATE);
    Context wrapper = new ContextWrapper(original) {
      @Override public SharedPreferences getSharedPreferences(String name, int mode) { return isolated; }
    };
    try {
      KeystoreCredentialStore store = new KeystoreCredentialStore(wrapper);
      store.replace("fake-refresh-secret");
      assertFalse(isolated.getString("refresh", "").contains("fake-refresh-secret"));
      assertEquals("fake-refresh-secret", new KeystoreCredentialStore(wrapper).read());
      store.clear(); assertEquals("", store.read());
    } finally { isolated.edit().clear().commit(); }
  }
  private static void await(BooleanSupplier condition) {
    long end = android.os.SystemClock.uptimeMillis() + 10000;
    while (!condition.getAsBoolean() && android.os.SystemClock.uptimeMillis() < end)
      android.os.SystemClock.sleep(20);
    assertTrue("Session operation timed out", condition.getAsBoolean());
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
  }
}
