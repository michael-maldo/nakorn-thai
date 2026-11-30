package dev.techlabs.staffplatform;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.*;
import android.widget.EditText;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.*;
import dev.techlabs.staffplatform.features.restaurantscheduling.*;
import java.util.concurrent.atomic.AtomicBoolean;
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
public class RestaurantSchedulingUiTest {
  TestStaffApplication app;
  @Before public void setup(){
    Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
    assertTrue("Wake device manually",c.getSystemService(PowerManager.class).isInteractive());
    assertFalse("Unlock device manually",c.getSystemService(KeyguardManager.class).isKeyguardLocked());
    app=(TestStaffApplication)c.getApplicationContext();app.reset(true);await(()->app.sessions().isAdmin());
  }
  @After public void cleanup(){if(app!=null)app.reset(true);}
  void await(java.util.function.BooleanSupplier test){
    long end=SystemClock.uptimeMillis()+5000;while(!test.getAsBoolean()&&SystemClock.uptimeMillis()<end)SystemClock.sleep(20);assertTrue(test.getAsBoolean());
  }
  void open(ActivityScenario<MainActivity> scenario){
    onView(withContentDescription("Settings")).perform(click());
    onView(withContentDescription("Restaurant Settings")).perform(scrollTo(),click());
    scenario.onActivity(a->{a.getSupportFragmentManager().executePendingTransactions();assertTrue(a.getSupportFragmentManager().findFragmentById(R.id.mainContent) instanceof RestaurantSchedulingFragment);});
    onView(withId(R.id.scheduleTimezone)).check(matches(withText("Australia/Melbourne")));
  }
  void enter(int id,String value){onView(withId(id)).perform(scrollTo(),replaceText(value),closeSoftKeyboard());}
  void addWindow(){
    onView(withId(R.id.scheduleAddWindow)).perform(scrollTo(),click());
    enter(R.id.scheduleOpens,"17:00:07");enter(R.id.scheduleCloses,"01:00:03");
  }
  void save(){onView(withId(R.id.scheduleSaveEntry)).perform(scrollTo(),click());}
  void rotate(ActivityScenario<MainActivity> s,int orientation,int configuration){
    s.onActivity(a->a.setRequestedOrientation(orientation));AtomicBoolean ready=new AtomicBoolean();
    await(()->{s.onActivity(a->ready.set(a.getResources().getConfiguration().orientation==configuration));return ready.get();});
    try { InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(500,5000); }
    catch(java.util.concurrent.TimeoutException e) { throw new AssertionError("Rotation did not settle",e); }
  }
  @Test public void rendersServerTimezoneOvernightSecondsAndClosedDates(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(withText(allOf(containsString("9:00:07"), containsString("12:00:03"), containsString("(next day)")))).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withText("Monday")).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withId(R.id.scheduleWindows)).check(matches(hasDescendant(withText("Closed"))));
      onView(withText(containsString("2026-10-04"))).perform(scrollTo()).check(matches(isDisplayed()));assertEquals(0,app.scheduling.writes);
    }
  }
  @Test public void timezoneRequiresConfirmationAndDedicatedVersionedSave(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);enter(R.id.scheduleTimezone,"Pacific/Auckland");onView(withId(R.id.scheduleSaveZone)).perform(scrollTo(),click());
      onView(withText(R.string.rs_confirm_zone)).inRoot(isDialog()).check(matches(isDisplayed()));assertEquals(0,app.scheduling.writes);
      onView(withText(R.string.rs_zone_save)).inRoot(isDialog()).perform(click());
      assertEquals(1,app.scheduling.writes);assertEquals("/settings",app.scheduling.lastPath);assertEquals(3,app.scheduling.lastBody.get("version").getAsLong());
      onView(withId(R.id.scheduleTimezone)).check(matches(withText("Pacific/Auckland")));
    }
  }
  @Test public void createOvernightWindowAndCancelWithoutWrite(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);addWindow();onView(withId(R.id.scheduleCancelEntry)).perform(scrollTo(),click());assertEquals(0,app.scheduling.writes);
      addWindow();save();assertEquals("POST",app.scheduling.lastMethod);assertEquals("01:00:03",app.scheduling.lastBody.get("closesAt").getAsString());
    }
  }
  @Test public void editPreservesSecondsAndDeleteRequiresConfirmation(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(withTagValue(is((Object)("schedule.edit."+FakeRestaurantSchedulingRepository.WINDOW)))).perform(scrollTo(),click());
      onView(withId(R.id.scheduleOpens)).perform(scrollTo()).check(matches(withText("09:00:07")));enter(R.id.scheduleOrder,"2");save();
      assertEquals("PUT",app.scheduling.lastMethod);assertEquals("09:00:07",app.scheduling.lastBody.get("opensAt").getAsString());
      onView(withTagValue(is((Object)("schedule.remove."+FakeRestaurantSchedulingRepository.WINDOW)))).perform(scrollTo(),click());
      onView(withText(R.string.rs_confirm_delete)).inRoot(isDialog()).check(matches(isDisplayed()));assertEquals(1,app.scheduling.writes);
      onView(withText(R.string.rs_remove)).inRoot(isDialog()).perform(click());assertEquals("DELETE",app.scheduling.lastMethod);
      assertTrue(app.scheduling.lastPath.endsWith("?version=5"));
    }
  }
  @Test public void closedDateCreateEditAndRemoveUseLocalValues(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(withId(R.id.scheduleAddDate)).perform(scrollTo(),click());enter(R.id.scheduleDate,"2026-12-25");enter(R.id.scheduleReason,"Holiday");save();
      assertEquals("/closed-dates",app.scheduling.lastPath);assertEquals("2026-12-25",app.scheduling.lastBody.get("closedDate").getAsString());
      onView(withTagValue(is((Object)("schedule.edit."+FakeRestaurantSchedulingRepository.CLOSURE)))).perform(scrollTo(),click());enter(R.id.scheduleReason,"Changed");save();assertEquals("PUT",app.scheduling.lastMethod);
      onView(withTagValue(is((Object)("schedule.remove."+FakeRestaurantSchedulingRepository.CLOSURE)))).perform(scrollTo(),click());onView(withText(R.string.rs_remove)).inRoot(isDialog()).perform(click());assertEquals("DELETE",app.scheduling.lastMethod);
    }
  }
  @Test public void equalTimesRejectedWithoutDiscardingInput(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);addWindow();enter(R.id.scheduleCloses,"17:00:07");save();assertEquals(0,app.scheduling.writes);
      onView(withId(R.id.scheduleMessage)).perform(scrollTo()).check(matches(withText(containsString("must differ"))));
      onView(withId(R.id.scheduleCloses)).perform(scrollTo()).check(matches(withText("17:00:07")));
    }
  }
  @Test public void recreationRetainsDraftAndSectionExpansion(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);addWindow();onView(withId(R.id.scheduleHoursHeader)).perform(scrollTo(),click());s.recreate();
      onView(withId(R.id.scheduleOpens)).perform(scrollTo()).check(matches(withText("17:00:07")));
      onView(withId(R.id.scheduleHoursBody)).check(matches(withEffectiveVisibility(Visibility.GONE)));
      assertEquals(0,app.scheduling.writes);
    }
  }
  @Test public void landscapePortraitRotationKeepsDraftAndActionsUsable(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);addWindow();rotate(s,ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,Configuration.ORIENTATION_LANDSCAPE);
      onView(withId(R.id.scheduleCloses)).perform(scrollTo()).check(matches(withText("01:00:03")));
      rotate(s,ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,Configuration.ORIENTATION_PORTRAIT);save();assertEquals(1,app.scheduling.writes);
    }
  }
  @Test public void unsavedNavigationConfirmationSurvivesRecreation(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);enter(R.id.scheduleTimezone,"Pacific/Auckland");onView(withContentDescription("Dashboard")).perform(click());
      onView(withText(R.string.rs_discard)).inRoot(isDialog()).check(matches(isDisplayed()));s.recreate();
      onView(withText(R.string.rs_discard_action)).inRoot(isDialog()).perform(click());
      s.onActivity(a->{a.getSupportFragmentManager().executePendingTransactions();assertEquals("dashboard",new ViewModelProvider(a).get(MainViewModel.class).getSelectedNavigation().getValue());});assertEquals(0,app.scheduling.writes);
    }
  }
  @Test public void failedSavePreservesDraftAndRequiresReload(){
    app.scheduling.failSave=true;
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);addWindow();save();assertEquals(1,app.scheduling.writes);
      onView(withId(R.id.scheduleMessage)).perform(scrollTo()).check(matches(withText(containsString("may have completed"))));
      onView(withId(R.id.scheduleSaveEntry)).check(matches(not(isEnabled())));
      onView(withId(R.id.scheduleOpens)).perform(scrollTo()).check(matches(withText("17:00:07")));
    }
  }
  @Test public void collapsedFlyoutOpensSchedulingAndRetainsRailMode(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      onView(withId(R.id.menuToggleButton)).perform(click());
      onView(withContentDescription("Settings")).perform(click());
      onView(withText("Restaurant Settings")).perform(scrollTo(),click());
      onView(withId(R.id.scheduleTimezone)).check(matches(withText("Australia/Melbourne")));
      s.onActivity(a->assertEquals(Boolean.FALSE,new ViewModelProvider(a).get(MainViewModel.class).getSidebarExpanded().getValue()));
      assertEquals(0,app.scheduling.writes);
    }
  }
  @Test public void unauthenticatedStartupDoesNotLoadScheduling(){
    app.reset(false);await(()->!app.sessions().state().busy);
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      onView(withId(R.id.loginUsername)).check(matches(isDisplayed()));
      onView(withId(R.id.scheduleTimezone)).check(doesNotExist());
      assertEquals(0,app.scheduling.reads);assertEquals(0,app.scheduling.writes);
    }
  }
  @Test public void nativeTimePickerSurvivesRecreationAndPreservesSeconds(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(withTagValue(is((Object)("schedule.edit."+FakeRestaurantSchedulingRepository.WINDOW)))).perform(scrollTo(),click());
      onView(withId(R.id.schedulePickOpen)).perform(scrollTo(),click());s.recreate();
      onView(withText(android.R.string.ok)).inRoot(isDialog()).perform(click());
      onView(withId(R.id.scheduleOpens)).perform(scrollTo()).check(matches(withText("09:00:07")));assertEquals(0,app.scheduling.writes);
    }
  }
  @Test public void logoutRemovesProtectedSchedulingContent(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);s.onActivity(a->app.sessions().logout());await(()->!app.sessions().isAdmin());
      onView(withId(R.id.loginUsername)).check(matches(isDisplayed()));onView(withId(R.id.scheduleTimezone)).check(doesNotExist());assertEquals(0,app.scheduling.writes);
    }
  }
}
