package dev.techlabs.staffplatform;

import android.content.Context;
import android.os.SystemClock;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import java.time.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ReservationsUiTest {
  TestStaffApplication app;
  void await(java.util.function.BooleanSupplier c){long end=SystemClock.uptimeMillis()+8000;while(!c.getAsBoolean()&&SystemClock.uptimeMillis()<end)SystemClock.sleep(20);assertTrue(c.getAsBoolean());}
  void visible(int id){long end=SystemClock.uptimeMillis()+8000;while(true){try{onView(withId(id)).check(matches(isDisplayed()));return;}catch(AssertionError e){if(SystemClock.uptimeMillis()>end)throw e;SystemClock.sleep(50);}}}
  @Before public void setup(){
    Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
    app=(TestStaffApplication)c.getApplicationContext();app.reset(true);await(()->app.sessions().isAdmin());
  }
  @After public void cleanup(){app.reset(true);}
  @Test public void emptyDateRefreshAndScreenshotAllowed(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Reservations")).perform(click());visible(R.id.resEmpty);
      onView(withId(R.id.resRefresh)).perform(click());visible(R.id.resEmpty);
      scenario.onActivity(a->assertFalse((a.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_SECURE)!=0));
      onView(withId(R.id.resDate)).perform(click());onView(withText("Cancel")).perform(click());
    }
  }
  @Test public void populatedBookingDisplaysActionsAndUsesFakeWrite(){
    String date=LocalDate.now(ZoneId.of("Australia/Melbourne")).toString();
    app.backend.reservationFixture="[{\"id\":\"00000000-0000-0000-0000-000000000001\",\"customerName\":\"Fixture Guest\",\"partySize\":2,\"requestedAt\":\""+date+"T18:30:00\",\"status\":\"REQUESTED\",\"version\":0,\"staffNote\":\"\"}]";
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Reservations")).perform(click());visible(R.id.resTitle);
      onView(withId(R.id.resStatus)).check(matches(withText("REQUESTED")));
      onView(withId(R.id.resMetricTotal)).check(matches(hasDescendant(withText("1"))));
      onView(withId(R.id.resDetailsButton)).perform(scrollTo(),click());
      onView(withId(R.id.resDetailReference)).check(matches(withText(org.hamcrest.Matchers.containsString("00000000-0000-0000-0000-000000000001"))));
      onView(withId(R.id.resNote)).perform(replaceText("Fixture note"),closeSoftKeyboard());
      onView(withText("CONFIRMED")).perform(scrollTo(),click());
      assertEquals(0,app.backend.reservationWrites.get());
      onView(withText("Confirm")).perform(click());await(()->app.backend.reservationWrites.get()==1);
      assertEquals(1,app.backend.reservationWrites.get());
    }
  }
}
