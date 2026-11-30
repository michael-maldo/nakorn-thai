package dev.techlabs.staffplatform.features.staffadmin;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.os.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.*;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class StaffAdminUiTest {
  TestStaffApplication app;int rotation,accelerometer;
  void await(java.util.function.BooleanSupplier c){long end=SystemClock.uptimeMillis()+5000;while(!c.getAsBoolean()&&SystemClock.uptimeMillis()<end)SystemClock.sleep(20);assertTrue(c.getAsBoolean());}
  @Before public void setup(){
    Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
    assertTrue(c.getSystemService(PowerManager.class).isInteractive());assertFalse(c.getSystemService(KeyguardManager.class).isKeyguardLocked());
    rotation=android.provider.Settings.System.getInt(c.getContentResolver(),"user_rotation",0);
    accelerometer=android.provider.Settings.System.getInt(c.getContentResolver(),"accelerometer_rotation",0);
    app=(TestStaffApplication)c.getApplicationContext();app.reset(true);await(()->app.sessions().isAdmin());
  }
  @After public void cleanup(){shell("cmd window user-rotation "+(accelerometer==0?"lock "+rotation:"free"));if(app!=null)app.reset(true);}
  void shell(String command){
    try(ParcelFileDescriptor p=InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);InputStream in=new FileInputStream(p.getFileDescriptor())){byte[] b=new byte[512];while(in.read(b)!=-1){}}
    catch(IOException e){throw new AssertionError(e);}
  }
  void open(){onView(withContentDescription("Settings")).perform(click());onView(withContentDescription("Staff Admin")).perform(scrollTo(),click());}
  void edit(){onView(withTagValue(is((Object)("staff.edit."+FakeStaffAdminRepository.FOH)))).perform(scrollTo(),click());}
  void rotate(ActivityScenario<MainActivity>s,boolean landscape){
    shell("cmd window user-rotation lock "+(landscape?1:0));AtomicBoolean ready=new AtomicBoolean();
    await(()->{s.onActivity(a->ready.set(a.getResources().getConfiguration().orientation==(landscape?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT)));return ready.get();});
  }
  @Test public void listingCreateRoleValidationAndCancel(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open();onView(withText("fixture-foh")).check(matches(isDisplayed()));onView(withId(R.id.staffAdd)).perform(click());
      onView(withId(R.id.staffName)).perform(scrollTo(),replaceText("new.fixture"),closeSoftKeyboard());
      onView(withId(R.id.staffSave)).perform(scrollTo(),click());onView(withId(R.id.staffMessage)).check(matches(withText(containsString("password"))));assertEquals(0,app.staffAdmin.writes);
      onView(withId(R.id.staffRole)).perform(scrollTo(),click());onData(allOf(is(instanceOf(String.class)),is("Kitchen (BOH)"))).perform(click());
      onView(withId(R.id.staffPassword)).perform(scrollTo(),replaceText("fixture-password"),closeSoftKeyboard());onView(withId(R.id.staffSave)).perform(scrollTo(),click());
      assertEquals(1,app.staffAdmin.writes);assertEquals("BOH",app.staffAdmin.savedRole);assertTrue(app.staffAdmin.receivedPassword);
      onView(withText("new.fixture")).check(matches(isDisplayed()));
      onView(withId(R.id.staffAdd)).perform(click());onView(withId(R.id.staffCancel)).perform(scrollTo(),click());assertEquals(1,app.staffAdmin.writes);
    }
  }
  @Test public void editDisableRequiresConfirmationAndDoesNotAllowUsernameChange(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open();edit();onView(withId(R.id.staffName)).check(matches(not(isEnabled())));
      onView(withId(R.id.staffEnabled)).perform(scrollTo(),click());onView(withId(R.id.staffSave)).perform(scrollTo(),click());
      onView(withText(R.string.sa_disable_title)).inRoot(isDialog()).check(matches(isDisplayed()));
      onView(withText(R.string.sa_disable_confirm)).inRoot(isDialog()).perform(click());
      assertEquals(1,app.staffAdmin.writes);assertFalse(app.staffAdmin.savedEnabled);
    }
  }
  @Test public void draftGuardAndRotationClearPassword(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open();onView(withId(R.id.staffAdd)).perform(click());
      onView(withId(R.id.staffName)).perform(scrollTo(),replaceText("draft.staff"),closeSoftKeyboard());
      onView(withId(R.id.staffPassword)).perform(scrollTo(),replaceText("fixture-password"),closeSoftKeyboard());
      onView(withContentDescription("Orders")).perform(click());onView(withText(R.string.bs_stay)).inRoot(isDialog()).perform(click());
      for(boolean landscape:new boolean[]{true,false}){
        rotate(s,landscape);s.recreate();
        onView(withId(R.id.staffName)).perform(scrollTo()).check(matches(withText("draft.staff")));
        onView(withId(R.id.staffPassword)).perform(scrollTo()).check(matches(withText("")));
      }
      assertEquals(0,app.staffAdmin.writes);
    }
  }
  @Test public void sensitiveEditorUsesSecureWindowAndDoesNotSavePasswordViewState(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open();onView(withId(R.id.staffAdd)).perform(click());
      s.onActivity(a->{
        assertFalse(a.findViewById(R.id.staffPassword).isSaveEnabled());
        assertTrue((a.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_SECURE)!=0);
      });
      assertEquals(0,app.staffAdmin.writes);
    }
  }
  @Test public void retrievalFailureAndRetry(){
    app.staffAdmin.failLoad=true;
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open();onView(withId(R.id.staffMessage)).check(matches(withText(containsString("unavailable"))));
      onView(withId(R.id.staffAdd)).check(matches(not(isEnabled())));
      app.staffAdmin.failLoad=false;onView(withId(R.id.staffReload)).perform(click());onView(withText("fixture-admin")).check(matches(isDisplayed()));
    }
  }
  @Test public void collapsedFlyoutAndLogout(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      onView(withId(R.id.menuToggleButton)).perform(click());onView(withContentDescription("Settings")).perform(click());
      onView(withText("Staff Admin")).perform(click());onView(withText(R.string.sa_title)).check(matches(isDisplayed()));
      s.onActivity(a->app.sessions().logout());await(()->!app.sessions().state().busy);
      onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));assertEquals(0,app.staffAdmin.writes);
    }
  }
}
