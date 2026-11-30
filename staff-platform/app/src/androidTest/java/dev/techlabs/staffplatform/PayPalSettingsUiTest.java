package dev.techlabs.staffplatform;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.*;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import dev.techlabs.staffplatform.features.paypal.PayPalSettingsFragment;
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
public class PayPalSettingsUiTest {
  private TestStaffApplication app;
  @Before public void setup(){
    Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
    assertTrue("Wake device manually before tests",context.getSystemService(PowerManager.class).isInteractive());
    assertFalse("Unlock device manually before tests",context.getSystemService(KeyguardManager.class).isKeyguardLocked());
    app=(TestStaffApplication)context.getApplicationContext();app.reset(true);await(()->app.sessions().isAdmin());
  }
  @After public void cleanup(){if(app!=null)app.reset(true);}
  private static void await(java.util.function.BooleanSupplier condition){
    long end=SystemClock.uptimeMillis()+5000;while(!condition.getAsBoolean()&&SystemClock.uptimeMillis()<end)SystemClock.sleep(20);
    assertTrue("Timed out waiting for state",condition.getAsBoolean());
  }
  private void open(ActivityScenario<MainActivity> scenario){
    onView(withContentDescription("Settings")).perform(click());
    onView(withContentDescription("PayPal Settings")).perform(scrollTo(),click());
    scenario.onActivity(a->{a.getSupportFragmentManager().executePendingTransactions();assertTrue(a.getSupportFragmentManager().findFragmentById(R.id.mainContent) instanceof PayPalSettingsFragment);});
    onView(withId(R.id.paypalSave)).check(matches(not(isEnabled())));
  }
  private void replace(){
    onView(withId(R.id.paypalReplace)).perform(scrollTo(),click());
    onView(withId(R.id.paypalSecret)).perform(scrollTo(),replaceText("fixture-replacement-only"),closeSoftKeyboard());
  }
  private void submit(){
    onView(withId(R.id.paypalSave)).perform(click());
    onView(withText(R.string.pp_confirm_save_title)).inRoot(isDialog()).check(matches(isDisplayed()));
    onView(withText(R.string.pp_continue)).inRoot(isDialog()).perform(click());
  }
  @Test public void nativeFormShowsPresenceWithoutRetrievingSecret(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);
      onView(withId(R.id.paypalSecret)).check(matches(withText("")));
      onView(withId(R.id.paypalSecret)).check(matches(withEffectiveVisibility(Visibility.GONE)));
      onView(withId(R.id.paypalSecretStatus)).perform(scrollTo()).check(matches(withText(containsString("Configured"))));
      onView(withId(R.id.paypalReplace)).perform(scrollTo(),click());
      onView(withId(R.id.paypalSecret)).check(matches(withText("")));
      onView(withId(R.id.paypalSecret)).check((view,error)->{
        if(error!=null)throw error;
        android.widget.EditText edit=(android.widget.EditText)view;
        assertFalse(edit.isSaveEnabled());assertFalse(edit.isSaveFromParentEnabled());
        assertEquals(android.text.method.PasswordTransformationMethod.class,edit.getTransformationMethod().getClass());
      });
    }
  }
  @Test public void replacementIsConfirmedAndClearedAfterSave(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);replace();submit();
      assertEquals(1,app.paypal.writes);assertTrue(app.paypal.replacementLength>0);
      onView(withId(R.id.paypalSecret)).check(matches(withText("")));
      onView(withId(R.id.paypalSave)).check(matches(not(isEnabled())));
    }
  }
  @Test public void unchangedSecretAndCancelNeverOverwriteCredentials(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);
      onView(withId(R.id.paypalClientId)).perform(scrollTo(),replaceText("draft-public-id"),closeSoftKeyboard());
      onView(withId(R.id.paypalCancel)).perform(click());assertEquals(0,app.paypal.writes);
      onView(withId(R.id.paypalClientId)).perform(scrollTo(),replaceText("updated-public-id"),closeSoftKeyboard());
      submit();assertEquals(0,app.paypal.replacementLength);assertFalse(app.paypal.clearRequested);
    }
  }
  @Test public void failedSaveClearsSecretAndRetainsNonSecretDraft(){
    app.paypal.failSave=true;
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);
      onView(withId(R.id.paypalClientId)).perform(scrollTo(),replaceText("draft-public-id"),closeSoftKeyboard());
      replace();submit();
      onView(withId(R.id.paypalSecret)).check(matches(withText("")));
      onView(withId(R.id.paypalClientId)).check(matches(withText("draft-public-id")));
      onView(withId(R.id.paypalMessage)).check(matches(withText(containsString("replacement input was cleared"))));
      assertEquals(1,app.paypal.writes);
    }
  }
  @Test public void recreationClearsSecretButRetainsDraftAndExpansion(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);
      onView(withId(R.id.paypalClientId)).perform(scrollTo(),replaceText("rotation-public-id"),closeSoftKeyboard());
      onView(withTagValue(is((Object)"paypal.section.3"))).perform(scrollTo(),click());
      replace();scenario.recreate();
      onView(withId(R.id.paypalSecret)).check(matches(withText("")));
      onView(withId(R.id.paypalClientId)).perform(scrollTo()).check(matches(withText("rotation-public-id")));
      onView(withId(R.id.paypalReturnUrl)).check(matches(withEffectiveVisibility(Visibility.GONE)));
      onView(withId(R.id.paypalMessage)).check(matches(withText(containsString("Re-enter"))));
      assertEquals(0,app.paypal.writes);
    }
  }
  @Test public void dirtyNavigationAndRestoredDialogRequireDiscard(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);replace();
      onView(withContentDescription("Orders")).perform(click());
      onView(withText(R.string.pp_stay)).inRoot(isDialog()).perform(click());
      onView(withId(R.id.paypalClientId)).perform(scrollTo(),replaceText("draft-public-id"),closeSoftKeyboard());
      onView(withContentDescription("Orders")).perform(click());scenario.recreate();
      onView(withText(R.string.pp_discard_title)).inRoot(isDialog()).check(matches(isDisplayed()));
      onView(withText(R.string.pp_discard)).inRoot(isDialog()).perform(click());
      scenario.onActivity(a->{a.getSupportFragmentManager().executePendingTransactions();assertTrue(a.getSupportFragmentManager().findFragmentById(R.id.mainContent) instanceof dev.techlabs.staffplatform.features.orders.OrdersFragment);});
      assertEquals(0,app.paypal.writes);
    }
  }
  @Test public void diagnosticsUseFakeBackendAndRequireConfirmation(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);onView(withId(R.id.paypalTest)).perform(scrollTo(),click());assertEquals(0,app.paypal.tests);
      onView(withText(R.string.pp_confirm_test_title)).inRoot(isDialog()).check(matches(isDisplayed()));
      onView(withText(R.string.pp_continue)).inRoot(isDialog()).perform(click());assertEquals(1,app.paypal.tests);
      onView(withId(R.id.paypalMessage)).check(matches(withText(containsString("No payment was created"))));
    }
  }
  @Test public void collapsedFlyoutAndBothOrientationsKeepNativeActionsUsable() throws Exception{
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withId(R.id.menuToggleButton)).perform(click());onView(withContentDescription("Settings")).perform(click());
      onView(withText("PayPal Settings")).perform(click());
      for(int orientation:new int[]{ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}){
        scenario.onActivity(a->a.setRequestedOrientation(orientation));
        AtomicBoolean rotated=new AtomicBoolean();int expected=orientation==ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT;
        await(()->{scenario.onActivity(a->rotated.set(a.getResources().getConfiguration().orientation==expected));return rotated.get();});
        // The orientation resource can update before Android removes its input-blocking rotation overlay.
        InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(500,5000);
        onView(withId(R.id.paypalSave)).check(matches(isCompletelyDisplayed()));
        onView(withId(R.id.paypalCancel)).check(matches(isCompletelyDisplayed()));
      }
      onView(withContentDescription("Settings")).perform(click());onView(withText("Business Settings")).perform(click());
      onView(withId(R.id.businessSave)).check(matches(isDisplayed()));
    }
  }
  @Test public void logoutPreventsReopeningProtectedPayPalContent(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);replace();scenario.onActivity(a->app.sessions().logout());await(()->!app.sessions().state().busy);
      onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
      scenario.onActivity(a->{new ViewModelProvider(a).get(MainViewModel.class).selectNavigation("settings.paypal");
        a.getSupportFragmentManager().executePendingTransactions();assertNull(a.getSupportFragmentManager().findFragmentById(R.id.mainContent));});
      assertEquals(0,app.paypal.writes);assertEquals(0,app.paypal.tests);
    }
  }
}
