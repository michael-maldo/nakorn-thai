package dev.techlabs.staffplatform;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import dev.techlabs.staffplatform.features.businesssettings.BusinessSettingsFragment;
import dev.techlabs.staffplatform.features.printer.PrinterFragment;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class BusinessSettingsUiTest {
  private TestStaffApplication app;
  @Before public void setup() {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    assertTrue("Wake device manually before UI tests",context.getSystemService(PowerManager.class).isInteractive());
    assertFalse("Unlock device manually before UI tests",context.getSystemService(KeyguardManager.class).isKeyguardLocked());
    app = (TestStaffApplication)context.getApplicationContext(); app.reset(true);
    await(() -> app.sessions().isAdmin());
  }
  @After public void cleanup() { if(app != null) app.reset(true); }
  private static void await(java.util.function.BooleanSupplier condition) {
    long end = SystemClock.uptimeMillis()+5000;
    while(!condition.getAsBoolean() && SystemClock.uptimeMillis()<end) SystemClock.sleep(20);
    assertTrue("Timed out waiting for state",condition.getAsBoolean());
  }
  private void open(ActivityScenario<MainActivity> scenario) {
    onView(withContentDescription("Settings")).perform(click());
    onView(withContentDescription("Business Settings")).perform(scrollTo(),click());
    scenario.onActivity(a -> {
      a.getSupportFragmentManager().executePendingTransactions();
      assertTrue(a.getSupportFragmentManager().findFragmentById(R.id.mainContent) instanceof BusinessSettingsFragment);
    });
    onView(withId(R.id.businessSave)).check(matches(not(isEnabled())));
  }
  @Test public void formRendersCancelAndSaveUseFakePersistence() {
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
      open(scenario);
      onView(withTagValue(is((Object)"reservationsEnabled"))).perform(scrollTo(),click());
      onView(withId(R.id.businessSave)).check(matches(isEnabled()));
      onView(withId(R.id.businessCancel)).perform(click());
      onView(withTagValue(is((Object)"reservationsEnabled"))).check(matches(not(isChecked())));
      assertEquals(0,app.settings.writes);
      onView(withTagValue(is((Object)"businessWebsiteUrl"))).perform(scrollTo(),replaceText("https://example.test"),closeSoftKeyboard());
      onView(withId(R.id.businessSave)).perform(click());
      onView(withId(R.id.businessMessage)).check(matches(withText("Business settings saved.")));
      assertEquals(1,app.settings.writes);
      assertEquals("https://example.test/",app.settings.saved.get("businessWebsiteUrl"));
      onView(withId(R.id.businessSave)).check(matches(not(isEnabled())));
    }
  }
  @Test public void draftAndSectionExpansionSurviveActivityRecreation() {
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
      open(scenario);
      onView(withTagValue(is((Object)"businessWebsiteUrl"))).perform(scrollTo(),replaceText("https://draft.example.test"),closeSoftKeyboard());
      onView(withTagValue(is((Object)"business.section.1"))).perform(scrollTo(),click());
      scenario.recreate();
      onView(withTagValue(is((Object)"businessWebsiteUrl"))).perform(scrollTo())
          .check(matches(withText("https://draft.example.test")));
      onView(withTagValue(is((Object)"orderingEnabled"))).check(matches(withEffectiveVisibility(Visibility.GONE)));
      onView(withId(R.id.businessSave)).check(matches(isEnabled()));
      assertEquals(1,app.settings.reads);
    }
  }
  @Test public void dirtyNavigationRequiresDiscardAndStayRetainsDraft() {
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
      open(scenario);
      onView(withTagValue(is((Object)"reservationsEnabled"))).perform(scrollTo(),click());
      onView(withContentDescription("Orders")).perform(click());
      onView(withText(R.string.bs_discard_title)).check(matches(isDisplayed()));
      onView(withText(R.string.bs_stay)).perform(click());
      onView(withId(R.id.businessSave)).check(matches(isEnabled()));
      onView(withContentDescription("Orders")).perform(click());
      onView(withText(R.string.bs_discard)).perform(click());
      scenario.onActivity(a -> {
        a.getSupportFragmentManager().executePendingTransactions();
        assertTrue(a.getSupportFragmentManager().findFragmentById(R.id.mainContent)
            instanceof dev.techlabs.staffplatform.features.orders.OrdersFragment);
      });
      assertEquals(0,app.settings.writes);
    }
  }
  @Test public void pendingDiscardDialogSurvivesRecreationAndContinuesNavigation() {
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
      open(scenario);
      onView(withTagValue(is((Object)"reservationsEnabled"))).perform(scrollTo(),click());
      onView(withContentDescription("Orders")).perform(click());
      scenario.recreate();
      // The restored dialog owns focus; do not let Espresso wait on the Activity's unfocused root.
      onView(withText(R.string.bs_discard_title)).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
          .check(matches(isDisplayed()));
      onView(withText(R.string.bs_discard)).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
          .perform(click());
      scenario.onActivity(a -> {
        a.getSupportFragmentManager().executePendingTransactions();
        assertTrue(a.getSupportFragmentManager().findFragmentById(R.id.mainContent)
            instanceof dev.techlabs.staffplatform.features.orders.OrdersFragment);
      });
      assertEquals(0,app.settings.writes);
    }
  }
  @Test public void collapsedFlyoutCanOpenBusinessAndPrinterWithoutIo() {
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
      onView(withId(R.id.menuToggleButton)).perform(click());
      onView(withContentDescription("Settings")).perform(click());
      onView(withText("Business Settings")).perform(click());
      onView(withId(R.id.businessSave)).check(matches(isDisplayed()));
      onView(withContentDescription("Settings")).perform(click());
      onView(withText("Printer")).perform(click());
      scenario.onActivity(a -> {
        a.getSupportFragmentManager().executePendingTransactions();
        assertTrue(a.getSupportFragmentManager().findFragmentById(R.id.mainContent) instanceof PrinterFragment);
        assertEquals(Boolean.FALSE,new ViewModelProvider(a).get(MainViewModel.class).getSidebarExpanded().getValue());
      });
      assertEquals(0,app.settings.writes);
    }
  }
  @Test public void failedSaveRetainsEditsAndAllowsCancel() {
    app.settings.failSave=true;
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
      open(scenario);
      onView(withTagValue(is((Object)"reservationsEnabled"))).perform(scrollTo(),click());
      onView(withId(R.id.businessSave)).perform(click());
      onView(withId(R.id.businessMessage)).check(matches(withText(containsString("Fake save failed"))));
      onView(withId(R.id.businessSave)).check(matches(isEnabled()));
      onView(withTagValue(is((Object)"reservationsEnabled"))).check(matches(isChecked()));
      onView(withId(R.id.businessCancel)).perform(click());
      assertEquals("false",app.settings.saved.get("reservationsEnabled"));
    }
  }
  @Test public void retrievalFailureCanReloadAuthoritativeValues() {
    app.settings.failLoad=true;
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
      open(scenario);
      onView(withId(R.id.businessMessage)).check(matches(withText(containsString("Fake retrieval unavailable"))));
      app.settings.failLoad=false;
      onView(withId(R.id.businessReload)).perform(click());
      onView(withTagValue(is((Object)"reservationsEnabled"))).perform(scrollTo()).check(matches(isEnabled()));
      assertEquals(2,app.settings.reads);
    }
  }
  @Test public void portraitAndLandscapeRetainDraftAndAccessibleActions() {
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
      open(scenario);
      onView(withTagValue(is((Object)"businessWebsiteUrl"))).perform(scrollTo(),replaceText("https://rotate.example.test"),closeSoftKeyboard());
      for(int orientation : new int[]{ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}) {
        scenario.onActivity(a -> a.setRequestedOrientation(orientation));
        int expected = orientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
        AtomicBoolean rotated=new AtomicBoolean();
        await(() -> { scenario.onActivity(a -> rotated.set(a.getResources().getConfiguration().orientation==expected)); return rotated.get(); });
        onView(withTagValue(is((Object)"businessWebsiteUrl"))).perform(scrollTo())
            .check(matches(withText("https://rotate.example.test")));
        onView(withId(R.id.businessSave)).check(matches(isCompletelyDisplayed()));
        onView(withId(R.id.businessCancel)).check(matches(isCompletelyDisplayed()));
        scenario.onActivity(a -> {
          View sections=a.findViewById(R.id.businessSections);
          assertTrue(sections.getWidth() <= a.findViewById(R.id.mainContent).getWidth());
        });
      }
      onView(withId(R.id.businessCancel)).perform(click());
      onView(withContentDescription("Orders")).perform(click());
      scenario.onActivity(a -> a.getSupportFragmentManager().executePendingTransactions());
    }
  }
  @Test public void logoutRemovesBusinessSettingsAndUnauthenticatedCannotReopen() {
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
      open(scenario); scenario.onActivity(a -> app.sessions().logout());
      await(() -> !app.sessions().state().busy);
      onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
      scenario.onActivity(a -> {
        new ViewModelProvider(a).get(MainViewModel.class).selectNavigation("settings.businessSettings");
        a.getSupportFragmentManager().executePendingTransactions();
        assertNull(a.getSupportFragmentManager().findFragmentById(R.id.mainContent));
      });
      assertEquals(1,app.settings.reads); assertEquals(0,app.settings.writes);
    }
  }
}
