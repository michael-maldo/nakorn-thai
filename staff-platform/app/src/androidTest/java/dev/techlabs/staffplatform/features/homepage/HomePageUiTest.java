package dev.techlabs.staffplatform.features.homepage;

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
import java.util.concurrent.*;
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
public class HomePageUiTest {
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
  void open(){onView(withContentDescription("Settings")).perform(click());onView(withContentDescription("Home Page")).perform(scrollTo(),click());}
  void choice(String id){onView(withTagValue(is((Object)("home.choice."+id)))).perform(scrollTo(),click());}
  void move(String id,String direction){onView(withTagValue(is((Object)("home."+direction+"."+id)))).perform(scrollTo(),click());}
  void rotate(ActivityScenario<MainActivity> s,boolean landscape){
    shell("cmd window user-rotation lock "+(landscape?1:0));AtomicBoolean ready=new AtomicBoolean();
    await(()->{s.onActivity(a->ready.set(a.getResources().getConfiguration().orientation==(landscape?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT)));return ready.get();});
  }
  @Test public void navigationSelectionOrderSaveAndCancelUseFakeOnly(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open();onView(withId(R.id.homeSave)).check(matches(not(isEnabled())));
      onView(withTagValue(is((Object)("home.choice."+FakeHomePageRepository.B)))).perform(scrollTo()).check(matches(withText(containsString("hidden on home page"))));
      choice(FakeHomePageRepository.B);move(FakeHomePageRepository.B,"up");
      onView(withTagValue(is((Object)("home.up."+FakeHomePageRepository.B)))).check(matches(not(isEnabled())));
      onView(withId(R.id.homeCancel)).perform(scrollTo(),click());assertEquals(0,app.homePage.writes);
      choice(FakeHomePageRepository.B);move(FakeHomePageRepository.B,"up");
      onView(withId(R.id.homeSave)).perform(scrollTo(),click());
      assertEquals(1,app.homePage.writes);assertEquals(FakeHomePageRepository.B,app.homePage.body.getAsJsonArray("collectionIds").get(0).getAsString());
      assertEquals(4,app.homePage.body.get("version").getAsInt());onView(withId(R.id.homeSave)).check(matches(not(isEnabled())));
    }
  }
  @Test public void emptySelectionAndDirtyNavigationGuard(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open();choice(FakeHomePageRepository.A);
      onView(withText(R.string.hp_empty)).perform(scrollTo()).check(matches(isDisplayed()));
      onView(withContentDescription("Orders")).perform(click());
      onView(withText(R.string.bs_stay)).inRoot(isDialog()).perform(click());
      onView(withId(R.id.homeSave)).perform(scrollTo(),click());
      assertEquals(0,app.homePage.body.getAsJsonArray("collectionIds").size());
    }
  }
  @Test public void refreshConfirmsDiscardAndFailedLoadCanRetry(){
    app.homePage.failLoad=true;
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open();onView(withId(R.id.homeMessage)).check(matches(withText(containsString("unavailable"))));
      app.homePage.failLoad=false;onView(withId(R.id.homeRefresh)).perform(click());
      choice(FakeHomePageRepository.B);onView(withId(R.id.homeRefresh)).perform(click());
      onView(withText(R.string.bs_stay)).inRoot(isDialog()).perform(click());onView(withId(R.id.homeSave)).check(matches(isEnabled()));
      onView(withId(R.id.homeRefresh)).perform(click());onView(withText(R.string.bs_discard)).inRoot(isDialog()).perform(click());
      onView(withTagValue(is((Object)("home.choice."+FakeHomePageRepository.B)))).check(matches(not(isChecked())));
      assertEquals(0,app.homePage.writes);
    }
  }
  @Test public void failedSaveKeepsDraftAndAllowsCancelWithoutRetry(){
    app.homePage.failSave=true;
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open();choice(FakeHomePageRepository.B);onView(withId(R.id.homeSave)).perform(scrollTo(),click());
      onView(withId(R.id.homeMessage)).check(matches(withText(containsString("uncertain"))));
      onView(withTagValue(is((Object)("home.choice."+FakeHomePageRepository.B)))).perform(scrollTo()).check(matches(isChecked()));
      onView(withId(R.id.homeCancel)).perform(scrollTo()).check(matches(isEnabled())).perform(click());
      onView(withTagValue(is((Object)("home.choice."+FakeHomePageRepository.B)))).perform(scrollTo()).check(matches(not(isChecked())));
      onView(withId(R.id.homeSave)).check(matches(not(isEnabled())));assertEquals(1,app.homePage.writes);
    }
  }
  @Test public void loadingAndRotationRetainDraft(){
    app.homePage.pendingLoad=new CompletableFuture<>();
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open();onView(withId(R.id.homeProgress)).check(matches(isDisplayed()));onView(withId(R.id.homePanel)).check(matches(not(isDisplayed())));
      app.homePage.pendingLoad.complete(app.homePage.saved);choice(FakeHomePageRepository.B);
      for(boolean landscape:new boolean[]{true,false}){
        rotate(s,landscape);s.recreate();
        onView(withTagValue(is((Object)("home.choice."+FakeHomePageRepository.B)))).perform(scrollTo()).check(matches(isChecked()));
        onView(withId(R.id.homeSave)).perform(scrollTo()).check(matches(isEnabled()));
      }
      assertEquals(0,app.homePage.writes);
    }
  }
  @Test public void collapsedFlyoutAndLogoutProtectHomePage(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      onView(withId(R.id.menuToggleButton)).perform(click());onView(withContentDescription("Settings")).perform(click());
      onView(withText("Home Page")).perform(click());onView(withId(R.id.homeTitle)).check(matches(isDisplayed()));
      s.onActivity(a->app.sessions().logout());await(()->!app.sessions().state().busy);
      onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));assertEquals(0,app.homePage.writes);
    }
  }
}
