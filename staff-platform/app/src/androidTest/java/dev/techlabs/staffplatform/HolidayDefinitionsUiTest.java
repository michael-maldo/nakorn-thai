package dev.techlabs.staffplatform;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.*;
import dev.techlabs.staffplatform.features.restaurantscheduling.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class HolidayDefinitionsUiTest {
  TestStaffApplication app;
  @Before public void setup() {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    assertTrue(context.getSystemService(PowerManager.class).isInteractive());
    assertFalse(context.getSystemService(KeyguardManager.class).isKeyguardLocked());
    app = (TestStaffApplication) context.getApplicationContext(); app.reset(true);
    long deadline = SystemClock.uptimeMillis() + 5000;
    while (!app.sessions().isAdmin() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(20);
    assertTrue(app.sessions().isAdmin());
  }
  @After public void cleanup() { app.reset(true); }
  private void open() {
    onView(withContentDescription("Settings")).perform(click());
    onView(withContentDescription("Restaurant Settings")).perform(scrollTo(), click());
    onView(withId(R.id.scheduleTimezone)).check(matches(withText("Australia/Melbourne")));
  }
  private void date(ActivityScenario<MainActivity> scenario, String field, String value) {
    scenario.onActivity(activity -> {
      RestaurantSchedulingFragment fragment = (RestaurantSchedulingFragment) activity.getSupportFragmentManager().findFragmentById(R.id.mainContent);
      new ViewModelProvider(fragment).get(HolidayViewModel.class).change(field, value);
    });
  }
  @Test public void expandCollapseAndExistingCardsRemainVisible() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      open(); onView(withId(R.id.holidayHeader)).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withId(R.id.holidayHeader)).perform(click());
      onView(withId(R.id.holidayBody)).check(matches(withEffectiveVisibility(Visibility.GONE)));
      onView(withId(R.id.holidayHeader)).perform(click());
      onView(withText(containsString("Christmas"))).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withId(R.id.scheduleDatesHeader)).perform(scrollTo()).check(matches(isDisplayed()));
    }
  }
  @Test public void addEditRemoveAndConfirm() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      open(); onView(withId(R.id.holidayAdd)).perform(scrollTo(), click());
      onView(withId(R.id.holidaySave)).check(matches(not(isEnabled())));
      onView(withId(R.id.holidayName)).perform(scrollTo(), replaceText("Summer break"), closeSoftKeyboard());
      date(scenario, "start", "2027-01-05"); date(scenario, "end", "2027-01-12");
      onView(withId(R.id.holidaySave)).perform(scrollTo(), click());
      assertEquals("POST", app.holidays.method);
      onView(withText(containsString("Summer break"))).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withTagValue(is((Object)("schedule.edit." + FakeHolidayRepository.ID)))).perform(scrollTo(), click());
      onView(withId(R.id.holidayName)).perform(scrollTo(), replaceText("Christmas updated"), closeSoftKeyboard());
      onView(withId(R.id.holidaySave)).perform(scrollTo(), click()); assertEquals("PUT", app.holidays.method);
      onView(withTagValue(is((Object)("schedule.remove." + FakeHolidayRepository.ID)))).perform(scrollTo(), click());
      onView(withText(containsString("Christmas updated"))).inRoot(isDialog()).check(matches(isDisplayed()));
      int count = app.holidays.writes;
      onView(withText(R.string.rs_remove)).inRoot(isDialog()).perform(click());
      assertEquals(count + 1, app.holidays.writes); assertEquals("DELETE", app.holidays.method);
    }
  }
  @Test public void recreationRetainsDraftAndDiscardRequiresConfirmation() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      open(); onView(withId(R.id.holidayAdd)).perform(scrollTo(), click());
      onView(withId(R.id.holidayName)).perform(scrollTo(), replaceText("Draft"), closeSoftKeyboard());
      scenario.recreate(); onView(withId(R.id.holidayName)).perform(scrollTo()).check(matches(withText("Draft")));
      onView(withId(R.id.holidayCancel)).perform(scrollTo(), click());
      onView(withText(R.string.rs_discard)).inRoot(isDialog()).check(matches(isDisplayed()));
      onView(withText(R.string.rs_discard_action)).inRoot(isDialog()).perform(click());
      assertEquals(0, app.holidays.writes);
    }
  }
  private void pick(ActivityScenario<MainActivity> scenario, int button, int year, int month, int day) {
    onView(withId(button)).perform(scrollTo(), click());
    scenario.onActivity(activity -> {
      RestaurantSchedulingFragment fragment = (RestaurantSchedulingFragment) activity.getSupportFragmentManager().findFragmentById(R.id.mainContent);
      androidx.fragment.app.DialogFragment picker = (androidx.fragment.app.DialogFragment) fragment.getChildFragmentManager().findFragmentByTag("schedule.picker");
      ((android.app.DatePickerDialog) picker.requireDialog()).updateDate(year, month - 1, day);
    });
    onView(withText(android.R.string.ok)).inRoot(isDialog()).perform(click());
  }
  @Test public void nativeDatePickersValidateRangeAndInactiveStatus() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      open(); onView(withId(R.id.holidayAdd)).perform(scrollTo(), click());
      onView(withId(R.id.holidayName)).perform(scrollTo(), replaceText("Picker holiday"), closeSoftKeyboard());
      pick(scenario, R.id.holidayStart, 2027, 1, 5);
      pick(scenario, R.id.holidayEnd, 2027, 1, 4);
      onView(withId(R.id.holidaySave)).perform(scrollTo()).check(matches(not(isEnabled())));
      pick(scenario, R.id.holidayEnd, 2027, 1, 12);
      onView(withId(R.id.holidayActive)).perform(scrollTo(), click());
      onView(withId(R.id.holidaySave)).perform(scrollTo(), click());
      onView(withText(allOf(containsString("Picker holiday"), containsString("Inactive"))))
          .perform(scrollTo()).check(matches(isDisplayed()));
    }
  }
  @Test public void surchargeValidationRecreationAndSummary() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      open(); onView(withId(R.id.holidayAdd)).perform(scrollTo(), click());
      onView(withId(R.id.holidayName)).perform(scrollTo(), replaceText("Surcharge"), closeSoftKeyboard());
      date(scenario, "start", "2027-01-05");
      onView(withId(R.id.holidaySurcharge)).perform(scrollTo(), replaceText("100.01"), closeSoftKeyboard());
      onView(withId(R.id.holidaySave)).perform(scrollTo()).check(matches(not(isEnabled())));
      onView(withId(R.id.holidaySurcharge)).perform(scrollTo(), replaceText("12.50"), closeSoftKeyboard());
      scenario.recreate();
      onView(withId(R.id.holidaySurcharge)).perform(scrollTo()).check(matches(withText("12.50")));
      onView(withId(R.id.holidaySave)).perform(scrollTo(), click());
      onView(withText(allOf(containsString("Surcharge"), containsString("12.50%"))))
          .perform(scrollTo()).check(matches(isDisplayed()));
    }
  }
  @Test public void unsavedNavigationRequiresConfirmation() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      open(); onView(withId(R.id.holidayAdd)).perform(scrollTo(), click());
      onView(withId(R.id.holidayName)).perform(scrollTo(), replaceText("Unsaved"), closeSoftKeyboard());
      onView(withContentDescription("Dashboard")).perform(click());
      onView(withText(R.string.rs_discard)).inRoot(isDialog()).check(matches(isDisplayed()));
      onView(withText(R.string.rs_discard_action)).inRoot(isDialog()).perform(click());
      assertEquals(0, app.holidays.writes);
    }
  }
  @Test public void uncertainSaveKeepsDraftAndDoesNotDisableScheduling() {
    app.holidays.failSave = true;
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      open(); onView(withId(R.id.holidayAdd)).perform(scrollTo(), click());
      onView(withId(R.id.holidayName)).perform(scrollTo(), replaceText("Uncertain"), closeSoftKeyboard());
      date(scenario, "start", "2027-01-05");
      onView(withId(R.id.holidaySave)).perform(scrollTo(), click());
      onView(withId(R.id.holidayMessage)).perform(scrollTo()).check(matches(withText(containsString("uncertain"))));
      onView(withId(R.id.holidayName)).perform(scrollTo()).check(matches(withText("Uncertain")));
      onView(withId(R.id.holidaySave)).check(matches(not(isEnabled())));
      onView(withId(R.id.scheduleAddWindow)).perform(scrollTo()).check(matches(isEnabled()));
      assertEquals(1, app.holidays.writes);
    }
  }
  @Test public void rotationPreservesHolidayDraft() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      open(); onView(withId(R.id.holidayAdd)).perform(scrollTo(), click());
      onView(withId(R.id.holidayName)).perform(scrollTo(), replaceText("Rotating draft"), closeSoftKeyboard());
      onView(withId(R.id.holidaySurcharge)).perform(scrollTo(), replaceText("12.50"), closeSoftKeyboard());
      rotate(scenario, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
          android.content.res.Configuration.ORIENTATION_PORTRAIT);
      onView(withId(R.id.holidayName)).perform(scrollTo()).check(matches(withText("Rotating draft")));
      onView(withId(R.id.holidaySurcharge)).perform(scrollTo()).check(matches(withText("12.50")));
      rotate(scenario, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
          android.content.res.Configuration.ORIENTATION_LANDSCAPE);
      onView(withId(R.id.holidayName)).perform(scrollTo()).check(matches(withText("Rotating draft")));
      onView(withId(R.id.holidaySurcharge)).perform(scrollTo()).check(matches(withText("12.50")));
      rotate(scenario, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
          android.content.res.Configuration.ORIENTATION_PORTRAIT);
      onView(withId(R.id.holidayName)).perform(scrollTo()).check(matches(withText("Rotating draft")));
      onView(withId(R.id.holidaySurcharge)).perform(scrollTo()).check(matches(withText("12.50")));
    }
  }
  private void rotate(ActivityScenario<MainActivity> scenario, int requested, int expected) {
    scenario.onActivity(activity -> activity.setRequestedOrientation(requested));
    java.util.concurrent.atomic.AtomicBoolean ready = new java.util.concurrent.atomic.AtomicBoolean();
    long deadline = SystemClock.uptimeMillis() + 5000;
    while (!ready.get() && SystemClock.uptimeMillis() < deadline) {
      scenario.onActivity(activity -> ready.set(activity.getResources().getConfiguration().orientation == expected));
      if (!ready.get()) SystemClock.sleep(20);
    }
    assertTrue("Device did not reach requested orientation", ready.get());
  }
  @Test public void holidayFailureDoesNotDisableSchedule() {
    app.holidays.failLoad = true;
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      open(); onView(withId(R.id.holidayMessage)).perform(scrollTo()).check(matches(withText(containsString("Could not"))));
      onView(withId(R.id.scheduleAddWindow)).perform(scrollTo()).check(matches(isEnabled()));
      onView(withId(R.id.scheduleAddDate)).perform(scrollTo()).check(matches(isEnabled()));
    }
  }
}
