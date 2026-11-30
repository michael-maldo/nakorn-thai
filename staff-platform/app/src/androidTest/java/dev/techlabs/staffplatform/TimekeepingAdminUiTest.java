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
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class TimekeepingAdminUiTest {
  TestStaffApplication app;
  void await(java.util.function.BooleanSupplier c){long end=SystemClock.uptimeMillis()+8000;while(!c.getAsBoolean()&&SystemClock.uptimeMillis()<end)SystemClock.sleep(20);assertTrue(c.getAsBoolean());}
  @Before public void setup(){Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
    app=(TestStaffApplication)c.getApplicationContext();app.reset(true);await(()->app.sessions().isAdmin());}
  @After public void cleanup(){app.reset(true);}
  @Test public void adminNavigationDisplaysFakeAttendanceAndRecreates(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Admin")).perform(scrollTo(),click());
      onView(withContentDescription("Timekeeping")).perform(scrollTo(),click());
      java.util.concurrent.atomic.AtomicBoolean loaded=new java.util.concurrent.atomic.AtomicBoolean();
      await(()->{scenario.onActivity(a->loaded.set(((android.widget.TextView)a.findViewById(R.id.tkSummary)).getText().toString().contains("Completed hours")));return loaded.get();});
      onView(withId(R.id.tkSummary)).check(matches(isDisplayed()));
      scenario.recreate();
      onView(withId(R.id.tkSummary)).check(matches(isDisplayed()));
      scenario.onActivity(a->assertFalse((a.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_SECURE)!=0));
    }
  }
  @Test public void dashboardSurvivesBothRequestedOrientations(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Admin")).perform(scrollTo(),click());
      onView(withContentDescription("Timekeeping")).perform(scrollTo(),click());
      for(int orientation:new int[]{android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}){
        scenario.onActivity(a->a.setRequestedOrientation(orientation));
        int expected=orientation==android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            ?android.content.res.Configuration.ORIENTATION_LANDSCAPE:android.content.res.Configuration.ORIENTATION_PORTRAIT;
        java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
        long end=SystemClock.uptimeMillis()+6000;
        do{scenario.onActivity(a->ready.set(a.getResources().getConfiguration().orientation==expected));if(!ready.get())SystemClock.sleep(20);}
        while(!ready.get()&&SystemClock.uptimeMillis()<end);
        org.junit.Assume.assumeTrue("Device did not honor the requested Activity orientation",ready.get());
        onView(withId(R.id.tkMetrics)).perform(scrollTo()).check(matches(isDisplayed()));
        onView(withId(R.id.tkClockIn)).perform(scrollTo()).check(matches(isDisplayed()));
      }
    }
  }
  @Test public void dashboardEmptyStateAndCollapsedSidebar(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Admin")).perform(scrollTo(),click());
      onView(withContentDescription("Timekeeping")).perform(scrollTo(),click());
      java.util.concurrent.atomic.AtomicBoolean loaded=new java.util.concurrent.atomic.AtomicBoolean();
      await(()->{scenario.onActivity(a->loaded.set(((android.widget.TextView)a.findViewById(R.id.tkSummary)).getText().toString().contains("Completed hours")));return loaded.get();});
      onView(withId(R.id.tkMetricClocked)).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withId(R.id.tkMetricCompleted)).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withId(R.id.tkMetricHours)).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withId(R.id.tkMetricOpen)).perform(scrollTo()).check(matches(isDisplayed()));
      scenario.onActivity(a->{
        android.view.ViewGroup grid=a.findViewById(R.id.tkMetrics);
        for(int i=0;i<grid.getChildCount();i++){
          android.graphics.Rect first=new android.graphics.Rect();grid.getChildAt(i).getHitRect(first);
          assertTrue("Metric card must have width",first.width()>0);
          for(int j=i+1;j<grid.getChildCount();j++){
            android.graphics.Rect other=new android.graphics.Rect();grid.getChildAt(j).getHitRect(other);
            assertFalse("Metric cards overlap",android.graphics.Rect.intersects(first,other));
          }
        }
      });
      onView(withId(R.id.tkClockIn)).perform(scrollTo()).check(matches(org.hamcrest.Matchers.not(isEnabled())));
      onView(withId(R.id.tkClockOut)).perform(scrollTo()).check(matches(org.hamcrest.Matchers.not(isEnabled())));
      onView(withText("No attendance records")).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withId(R.id.tkPagination)).check(matches(withEffectiveVisibility(Visibility.GONE)));
      onView(withId(R.id.menuToggleButton)).perform(click());
      onView(withText("Manage attendance")).perform(scrollTo()).check(matches(isDisplayed()));
    }
  }
  @Test public void errorRetryAndDatePicker(){
    app.backend.timekeepingFail=true;
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Admin")).perform(scrollTo(),click());
      onView(withContentDescription("Timekeeping")).perform(scrollTo(),click());
      java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
      await(()->{scenario.onActivity(a->ready.set(a.findViewById(R.id.tkRetry).getVisibility()==android.view.View.VISIBLE));return ready.get();});
      app.backend.timekeepingFail=false;onView(withId(R.id.tkRetry)).perform(scrollTo(),click());
      await(()->{scenario.onActivity(a->ready.set(a.findViewById(R.id.tkDate).isEnabled()));return ready.get();});
      onView(withId(R.id.tkDate)).perform(scrollTo(),click());
      onView(withText("Cancel")).perform(click());
      onView(withId(R.id.tkDate)).perform(scrollTo()).check(matches(isDisplayed()));
    }
  }
  @Test public void failedRefreshKeepsPriorRecordsAndMarksThemStale(){
    app.backend.staffFixture="[{\"id\":\"00000000-0000-0000-0000-000000000002\",\"username\":\"fixture\",\"role\":\"FOH\",\"enabled\":true,\"version\":0}]";
    app.backend.timekeepingFixture="{\"entries\":[{\"id\":\"00000000-0000-0000-0000-000000000003\",\"staffUserId\":\"00000000-0000-0000-0000-000000000002\",\"clockIn\":\"2030-10-10T00:00:00Z\",\"clockOut\":null,\"open\":true}],\"page\":0,\"size\":25,\"totalElements\":1,\"completedSeconds\":0,\"openShiftCount\":1}";
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Admin")).perform(scrollTo(),click());
      onView(withContentDescription("Timekeeping")).perform(scrollTo(),click());
      java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
      await(()->{scenario.onActivity(a->ready.set(((android.view.ViewGroup)a.findViewById(R.id.tkRows)).getChildCount()==1));return ready.get();});
      app.backend.timekeepingFail=true;onView(withId(R.id.tkRefresh)).perform(click());
      await(()->{scenario.onActivity(a->ready.set(a.findViewById(R.id.tkRetry).getVisibility()==android.view.View.VISIBLE));return ready.get();});
      onView(withId(R.id.tkMessage)).check(matches(withText(org.hamcrest.Matchers.containsString("earlier load"))));
      onView(withText("fixture")).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withId(R.id.tkClockIn)).perform(scrollTo()).check(matches(org.hamcrest.Matchers.not(isEnabled())));
    }
  }
  @Test public void employeeSearchFiltersChoices(){
    app.backend.staffFixture="[{\"id\":\"00000000-0000-0000-0000-000000000002\",\"username\":\"fixture\",\"role\":\"FOH\",\"enabled\":true,\"version\":0},{\"id\":\"00000000-0000-0000-0000-000000000003\",\"username\":\"other\",\"role\":\"BOH\",\"enabled\":true,\"version\":0}]";
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Admin")).perform(scrollTo(),click());
      onView(withContentDescription("Timekeeping")).perform(scrollTo(),click());
      java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
      await(()->{scenario.onActivity(a->ready.set(a.findViewById(R.id.tkEmployee).isEnabled()));return ready.get();});
      onView(withId(R.id.tkEmployee)).perform(scrollTo(),click());
      onView(withHint("Search employees")).perform(replaceText("fixt"),closeSoftKeyboard());
      onView(withText("fixture")).perform(click());
      await(()->{scenario.onActivity(a->ready.set(a.findViewById(R.id.tkClockIn).isEnabled()));return ready.get();});
      assertEquals(0,app.backend.timekeepingWrites.get());
    }
  }
  @Test public void selectEmployeeAndConfirmClockInAndOut(){
    app.backend.staffFixture="[{\"id\":\"00000000-0000-0000-0000-000000000002\",\"username\":\"fixture\",\"role\":\"FOH\",\"enabled\":true,\"version\":0}]";
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Admin")).perform(scrollTo(),click());
      onView(withContentDescription("Timekeeping")).perform(scrollTo(),click());
      java.util.concurrent.atomic.AtomicBoolean loaded=new java.util.concurrent.atomic.AtomicBoolean();
      await(()->{scenario.onActivity(a->loaded.set(a.findViewById(R.id.tkEmployee).isEnabled()));return loaded.get();});
      onView(withId(R.id.tkEmployee)).perform(scrollTo(),click());onView(withText("fixture")).perform(click());
      await(()->{scenario.onActivity(a->loaded.set(a.findViewById(R.id.tkClockIn).isEnabled()));return loaded.get();});
      onView(withId(R.id.tkClockIn)).perform(scrollTo(),click());onView(withText("Confirm Clock In")).perform(click());
      await(()->app.backend.timekeepingWrites.get()==1);
      await(()->{scenario.onActivity(a->loaded.set(a.findViewById(R.id.tkClockOut).isEnabled()));return loaded.get();});
      onView(withId(R.id.tkClockOut)).perform(scrollTo(),click());onView(withText("Confirm Clock Out")).perform(click());
      await(()->app.backend.timekeepingWrites.get()==2);
      assertEquals(2,app.backend.timekeepingWrites.get());
    }
  }
  @Test public void manualEntryCorrectionAndAuditUseFakeBackend(){
    app.backend.staffFixture="[{\"id\":\"00000000-0000-0000-0000-000000000002\",\"username\":\"fixture\",\"role\":\"FOH\",\"enabled\":true,\"version\":0}]";
    app.backend.timekeepingFixture="{\"entries\":[{\"id\":\"00000000-0000-0000-0000-000000000003\",\"staffUserId\":\"00000000-0000-0000-0000-000000000002\",\"clockIn\":\"2030-10-10T00:00:00Z\",\"clockOut\":null,\"open\":true,\"version\":2}],\"page\":0,\"size\":25,\"totalElements\":1,\"completedSeconds\":0,\"openShiftCount\":1}";
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Admin")).perform(scrollTo(),click());
      onView(withContentDescription("Timekeeping")).perform(scrollTo(),click());
      java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
      await(()->{scenario.onActivity(a->ready.set(a.findViewById(R.id.tkEmployee).isEnabled()));return ready.get();});
      onView(withId(R.id.tkEmployee)).perform(scrollTo(),click());onView(withText("fixture")).perform(click());
      await(()->{scenario.onActivity(a->ready.set(a.findViewById(R.id.tkManual).isEnabled()));return ready.get();});
      onView(withId(R.id.tkManual)).perform(scrollTo(),click());
      onView(withId(R.id.tkPickStart)).perform(click());
      onView(withText("Cancel")).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).perform(click());
      onView(withHint(org.hamcrest.Matchers.startsWith("Clock in:"))).perform(replaceText("2026-10-10T12:00:00+11:00"),closeSoftKeyboard());
      onView(withHint(org.hamcrest.Matchers.startsWith("Clock out with offset"))).perform(replaceText("2026-10-10T13:00:00+11:00"),closeSoftKeyboard());
      onView(withHint("Audit reason (required)")).perform(replaceText("fixture"),closeSoftKeyboard());
      onView(withText("Save")).perform(click());await(()->app.backend.timekeepingWrites.get()==1);
      await(()->{scenario.onActivity(a->ready.set(a.findViewById(R.id.tkManual).isEnabled()));return ready.get();});
      onView(withId(R.id.tkShiftDetails)).perform(scrollTo(),click());
      onView(withText("Audit history")).perform(click());onView(withText("No audit events.")).check(matches(isDisplayed()));
      onView(withText("Close")).perform(click());
      onView(withId(R.id.tkShiftDetails)).perform(scrollTo(),click());
      onView(withText("Correct")).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).perform(click());
      onView(withHint("Audit reason (required)")).perform(replaceText("fixture correction"),closeSoftKeyboard());
      onView(withText("Save")).perform(click());await(()->app.backend.timekeepingWrites.get()==2);
    }
  }
  @Test public void displaysSyntheticOpenShiftAndDetails(){
    app.backend.staffFixture="[{\"id\":\"00000000-0000-0000-0000-000000000002\",\"username\":\"fixture\",\"role\":\"FOH\",\"enabled\":true,\"version\":0}]";
    app.backend.timekeepingFixture="{\"entries\":[{\"id\":\"00000000-0000-0000-0000-000000000003\",\"staffUserId\":\"00000000-0000-0000-0000-000000000002\",\"clockIn\":\"2030-10-10T00:00:00Z\",\"clockOut\":null,\"open\":true}],\"page\":0,\"size\":25,\"totalElements\":1,\"completedSeconds\":0,\"openShiftCount\":1}";
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Admin")).perform(scrollTo(),click());
      onView(withContentDescription("Timekeeping")).perform(scrollTo(),click());
      java.util.concurrent.atomic.AtomicBoolean loaded=new java.util.concurrent.atomic.AtomicBoolean();
      await(()->{scenario.onActivity(a->loaded.set(((android.view.ViewGroup)a.findViewById(R.id.tkRows)).getChildCount()==1));return loaded.get();});
      onView(withText(org.hamcrest.Matchers.containsString("fixture"))).perform(scrollTo(),click());
      onView(withText(org.hamcrest.Matchers.containsString("Record:"))).check(matches(isDisplayed()));
    }
  }
}
