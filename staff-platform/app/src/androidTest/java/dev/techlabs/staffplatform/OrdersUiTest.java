package dev.techlabs.staffplatform;

import android.content.Context;
import android.os.SystemClock;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import org.junit.*;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class OrdersUiTest {
  TestStaffApplication app;
  void await(java.util.function.BooleanSupplier condition) {
    long end = SystemClock.uptimeMillis() + 8000;
    while (!condition.getAsBoolean() && SystemClock.uptimeMillis() < end) SystemClock.sleep(20);
    assertTrue(condition.getAsBoolean());
  }
  @Before public void setup() {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    app = (TestStaffApplication) context.getApplicationContext(); app.reset(true);
    app.backend.orderFixture = "[{\"id\":\"00000000-0000-0000-0000-000000000001\","
        + "\"reference\":\"FAKE123\",\"status\":\"NEW\",\"version\":1,"
        + "\"paymentMethod\":\"PAY_AT_RESTAURANT\",\"items\":[]}]";
    await(() -> app.sessions().isAdmin());
  }
  @Test public void ordersNavigationShowsSyntheticQueueAndSurvivesRecreation() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      onView(withContentDescription("Orders")).perform(click());
      await(() -> app.ordersGraph().monitor.snapshot().find("00000000-0000-0000-0000-000000000001") != null);
      onView(withId(R.id.orderListNew)).check(matches(isDisplayed()));
      onView(withText("#FAKE123")).check(matches(isDisplayed()));
      onView(withContentDescription("Order FAKE123, NEW. View details and actions.")).perform(click());
      onView(withText("Accept order")).check(matches(isDisplayed()));
      onView(withText("Close")).perform(click());
      scenario.recreate();
      onView(withId(R.id.orderListNew)).check(matches(isDisplayed()));
      onView(withText("#FAKE123")).check(matches(isDisplayed()));
    }
  }
  @Test public void boardRemainsAvailableAcrossPortraitAndLandscape() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      onView(withContentDescription("Orders")).perform(click());
      await(() -> app.ordersGraph().monitor.snapshot().find("00000000-0000-0000-0000-000000000001") != null);
      for (int orientation : new int[] {
          android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
          android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }) {
        scenario.onActivity(activity -> activity.setRequestedOrientation(orientation));
        int expected = orientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            ? android.content.res.Configuration.ORIENTATION_LANDSCAPE
            : android.content.res.Configuration.ORIENTATION_PORTRAIT;
        java.util.concurrent.atomic.AtomicBoolean ready = new java.util.concurrent.atomic.AtomicBoolean();
        long deadline = SystemClock.uptimeMillis() + 8000;
        do {
          scenario.onActivity(activity -> ready.set(
              activity.getResources().getConfiguration().orientation == expected));
          if (!ready.get()) SystemClock.sleep(20);
        } while (!ready.get() && SystemClock.uptimeMillis() < deadline);
        org.junit.Assume.assumeTrue("Device did not honor the requested Activity orientation", ready.get());
        onView(withId(R.id.orderListNew)).check(matches(isDisplayed()));
      }
    }
  }
  @Test public void newOrderAlertCanBeAcknowledgedFromShell() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      await(() -> app.ordersGraph().monitor.snapshot().lastSync > 0);
      app.backend.orderFixture = "[{\"id\":\"00000000-0000-0000-0000-000000000001\","
          + "\"reference\":\"FAKE123\",\"status\":\"NEW\",\"version\":1,\"items\":[]},"
          + "{\"id\":\"00000000-0000-0000-0000-000000000002\","
          + "\"reference\":\"FAKE124\",\"status\":\"NEW\",\"version\":1,\"items\":[]}]";
      app.ordersGraph().monitor.refresh();
      await(() -> app.ordersGraph().monitor.snapshot().unacknowledged == 1);
      onView(withId(R.id.orderAcknowledge)).check(matches(isDisplayed())).perform(click());
      await(() -> app.ordersGraph().monitor.snapshot().unacknowledged == 0);
      onView(withId(R.id.orderAlertBar)).check(matches(withEffectiveVisibility(Visibility.GONE)));
    }
  }
}
