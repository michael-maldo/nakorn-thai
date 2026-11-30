package dev.techlabs.staffplatform;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.*;
import androidx.lifecycle.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import dev.techlabs.staffplatform.features.smtpsettings.*;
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
public class SmtpSettingsUiTest{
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
    onView(withContentDescription("Email / SMTP")).perform(scrollTo(),click());
    scenario.onActivity(a->{a.getSupportFragmentManager().executePendingTransactions();assertTrue(a.getSupportFragmentManager().findFragmentById(R.id.mainContent) instanceof SmtpSettingsFragment);});
    onView(withId(R.id.smtpSave)).check(matches(not(isEnabled())));
  }
  private void password(){
    onView(withId(R.id.smtpReplace)).perform(scrollTo(),click());
    onView(withId(R.id.smtpPassword)).perform(scrollTo(),replaceText("fixture-replacement-only"),closeSoftKeyboard());
  }
  private void confirm(){onView(withText(R.string.smtp_continue)).inRoot(isDialog()).perform(click());}
  private void save(){onView(withId(R.id.smtpSave)).perform(click());onView(withText(R.string.smtp_confirm_save_title)).inRoot(isDialog()).check(matches(isDisplayed()));confirm();}
  @Test public void nativeFieldsAndPasswordPresenceRenderWithoutPasswordValue(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);onView(withId(R.id.smtpHost)).perform(scrollTo()).check(matches(withText("smtp.example.test")));
      onView(withId(R.id.smtpPort)).perform(scrollTo()).check(matches(withText("587")));
      onView(withId(R.id.smtpStarttls)).perform(scrollTo()).check(matches(isChecked()));
      onView(withId(R.id.smtpPassword)).check(matches(withText("")));
      onView(withId(R.id.smtpPassword)).check(matches(withEffectiveVisibility(Visibility.GONE)));
      onView(withId(R.id.smtpPasswordStatus)).perform(scrollTo()).check(matches(withText(containsString("Configured"))));
      onView(withId(R.id.smtpReplace)).perform(scrollTo(),click());
      onView(withId(R.id.smtpPassword)).check((view,error)->{
        if(error!=null)throw error;android.widget.EditText edit=(android.widget.EditText)view;
        assertFalse(edit.isSaveEnabled());assertFalse(edit.isSaveFromParentEnabled());
        assertEquals(android.text.method.PasswordTransformationMethod.class,edit.getTransformationMethod().getClass());
      });
    }
  }
  @Test public void cancelAndSaveUseVersionedFakeConfiguration(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);onView(withId(R.id.smtpStarttls)).perform(scrollTo(),click());
      onView(withId(R.id.smtpCancel)).perform(click());assertEquals(0,app.smtp.writes);
      onView(withId(R.id.smtpStarttls)).check(matches(isChecked()));
      onView(withId(R.id.smtpHost)).perform(scrollTo(),replaceText("changed.example.test"),closeSoftKeyboard());save();
      assertEquals(1,app.smtp.writes);assertEquals(7,app.smtp.lastVersion);assertEquals(0,app.smtp.passwordLength);
      assertEquals("changed.example.test",app.smtp.fields.get("host"));onView(withId(R.id.smtpSave)).check(matches(not(isEnabled())));
    }
  }
  @Test public void replacementAndExplicitClearUseDistinctOperations(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);password();save();assertTrue(app.smtp.passwordLength>0);assertFalse(app.smtp.clearRequested);
      onView(withId(R.id.smtpPassword)).check(matches(withText("")));
      onView(withId(R.id.smtpClear)).perform(scrollTo(),click());save();assertTrue(app.smtp.clearRequested);assertEquals(0,app.smtp.passwordLength);
    }
  }
  @Test public void saveFailurePreservesPublicDraftClearsPasswordAndDoesNotRetry(){
    app.smtp.failSave=true;
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);onView(withId(R.id.smtpHost)).perform(scrollTo(),replaceText("draft.example.test"),closeSoftKeyboard());password();save();
      onView(withId(R.id.smtpPassword)).check(matches(withText("")));
      onView(withId(R.id.smtpHost)).perform(scrollTo()).check(matches(withText("draft.example.test")));
      onView(withId(R.id.smtpMessage)).check(matches(withText(containsString("may have completed"))));assertEquals(1,app.smtp.writes);
    }
  }
  @Test public void invalidPortAndSenderShowErrorsAndBlockSave(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);onView(withId(R.id.smtpPort)).perform(scrollTo(),replaceText("65536"),closeSoftKeyboard());
      onView(withId(R.id.smtpSave)).check(matches(not(isEnabled())));
      onView(withId(R.id.smtpPortInput)).check((view,error)->{if(error!=null)throw error;assertNotNull(((com.google.android.material.textfield.TextInputLayout)view).getError());});
      onView(withId(R.id.smtpPort)).perform(replaceText("587"),closeSoftKeyboard());
      onView(withId(R.id.smtpFrom)).perform(scrollTo(),replaceText("invalid"),closeSoftKeyboard());onView(withId(R.id.smtpSave)).check(matches(not(isEnabled())));
    }
  }
  @Test public void recreationRetainsDraftAndSectionsButClearsPassword(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);onView(withId(R.id.smtpHost)).perform(scrollTo(),replaceText("draft.example.test"),closeSoftKeyboard());
      onView(withTagValue(is((Object)"smtp.section.0"))).perform(scrollTo(),click());password();scenario.recreate();
      onView(withId(R.id.smtpPassword)).check(matches(withText("")));
      onView(withId(R.id.smtpHost)).check(matches(withEffectiveVisibility(Visibility.GONE)));
      onView(withTagValue(is((Object)"smtp.section.0"))).perform(scrollTo(),click());
      onView(withId(R.id.smtpHost)).perform(scrollTo()).check(matches(withText("draft.example.test")));
      onView(withId(R.id.smtpMessage)).check(matches(withText(containsString("Re-enter"))));assertEquals(0,app.smtp.writes);
    }
  }
  @Test public void backgroundingClearsPasswordWithoutSaving(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);password();scenario.moveToState(Lifecycle.State.CREATED);scenario.moveToState(Lifecycle.State.RESUMED);
      onView(withId(R.id.smtpPassword)).check(matches(withText("")));
      onView(withId(R.id.smtpMessage)).check(matches(withText(containsString("Re-enter"))));assertEquals(0,app.smtp.writes);
    }
  }
  @Test public void dirtyNavigationDialogSurvivesRecreation(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);onView(withId(R.id.smtpHost)).perform(scrollTo(),replaceText("draft.example.test"),closeSoftKeyboard());
      onView(withContentDescription("Orders")).perform(click());onView(withText(R.string.smtp_stay)).inRoot(isDialog()).perform(click());
      onView(withId(R.id.smtpSave)).check(matches(isEnabled()));
      onView(withContentDescription("Orders")).perform(click());scenario.recreate();
      onView(withText(R.string.smtp_discard_title)).inRoot(isDialog()).check(matches(isDisplayed()));
      onView(withText(R.string.smtp_discard)).inRoot(isDialog()).perform(click());
      scenario.onActivity(a->{a.getSupportFragmentManager().executePendingTransactions();assertTrue(a.getSupportFragmentManager().findFragmentById(R.id.mainContent) instanceof dev.techlabs.staffplatform.features.orders.OrdersFragment);});
      assertEquals(0,app.smtp.writes);
    }
  }
  @Test public void connectionTestIsConfirmedAndUsesOnlySavedConfiguration(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);onView(withId(R.id.smtpTest)).perform(scrollTo(),click());assertEquals(0,app.smtp.diagnostics);
      onView(withText(R.string.smtp_confirm_test_title)).inRoot(isDialog()).check(matches(isDisplayed()));confirm();
      assertEquals(1,app.smtp.diagnostics);assertNull(app.smtp.lastRecipient);assertEquals(7,app.smtp.lastVersion);
      onView(withId(R.id.smtpMessage)).check(matches(withText(containsString("No email was sent"))));
      onView(withId(R.id.smtpStarttls)).perform(scrollTo(),click());onView(withId(R.id.smtpTest)).check(matches(not(isEnabled())));
    }
  }
  @Test public void testEmailRecipientValidationConfirmationAndDuplicatePrevention(){
    app.smtp.pendingDiagnostic=new CompletableFuture<>();
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);
      // Espresso's root/layout wait stalled between focused caption updates on this emulator.
      // Exercise the actual EditText listener on main and assert both validation and button state.
      scenario.onActivity(a -> {
        android.widget.EditText input=a.findViewById(R.id.smtpRecipient);
        com.google.android.material.textfield.TextInputLayout field=a.findViewById(R.id.smtpRecipientInput);
        input.setText("bad");
        assertNotNull(field.getError());
        assertFalse(a.findViewById(R.id.smtpSend).isEnabled());
        input.setText("recipient@example.test");
        assertNull(field.getError());
        assertTrue(a.findViewById(R.id.smtpSend).isEnabled());
      });
      onView(withId(R.id.smtpSend)).perform(scrollTo(),click());assertEquals(0,app.smtp.diagnostics);
      onView(withText(containsString("recipient@example.test"))).inRoot(isDialog()).check(matches(isDisplayed()));confirm();
      assertEquals(1,app.smtp.diagnostics);assertEquals("recipient@example.test",app.smtp.lastRecipient);
      onView(withId(R.id.smtpSend)).check(matches(not(isEnabled())));onView(withId(R.id.smtpTest)).check(matches(not(isEnabled())));
      scenario.onActivity(a->app.smtp.pendingDiagnostic.complete(new SmtpSettingsApi.Diagnostic(app.smtp.snapshot(),"VALID")));
      onView(withId(R.id.smtpMessage)).check(matches(withText(containsString("Inbox delivery is not confirmed"))));
    }
  }
  @Test public void reloadRetriesFailedRetrievalWithoutDiagnostic(){
    app.smtp.failLoad=true;
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);app.smtp.failLoad=false;onView(withId(R.id.smtpReload)).perform(click());
      onView(withId(R.id.smtpHost)).perform(scrollTo()).check(matches(withText("smtp.example.test")));
      assertEquals(2,app.smtp.reads);assertEquals(0,app.smtp.diagnostics);
    }
  }
  @Test public void collapsedNavigationAndBothOrientationsKeepActionsAccessible()throws Exception{
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      onView(withId(R.id.menuToggleButton)).perform(click());onView(withContentDescription("Settings")).perform(click());
      onView(withText("Email / SMTP")).perform(click());
      for(int orientation:new int[]{ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}){
        scenario.onActivity(a->a.setRequestedOrientation(orientation));AtomicBoolean rotated=new AtomicBoolean();
        int expected=orientation==ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT;
        await(()->{scenario.onActivity(a->rotated.set(a.getResources().getConfiguration().orientation==expected));return rotated.get();});
        InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(500,5000);
        onView(withId(R.id.smtpSave)).check(matches(isCompletelyDisplayed()));onView(withId(R.id.smtpCancel)).check(matches(isCompletelyDisplayed()));
      }
      onView(withContentDescription("Settings")).perform(click());onView(withText("Business Settings")).perform(click());
      onView(withId(R.id.businessSave)).check(matches(isDisplayed()));
    }
  }
  @Test public void logoutRemovesCredentialsAndBlocksReopening(){
    try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
      open(scenario);password();scenario.onActivity(a->app.sessions().logout());await(()->!app.sessions().state().busy);
      onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
      scenario.onActivity(a->{new ViewModelProvider(a).get(MainViewModel.class).selectNavigation("settings.emailSmtp");
        a.getSupportFragmentManager().executePendingTransactions();assertNull(a.getSupportFragmentManager().findFragmentById(R.id.mainContent));});
      assertEquals(0,app.smtp.writes);assertEquals(0,app.smtp.diagnostics);
    }
  }
}
