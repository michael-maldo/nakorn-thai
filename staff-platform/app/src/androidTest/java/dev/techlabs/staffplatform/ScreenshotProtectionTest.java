package dev.techlabs.staffplatform;

import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Window;
import android.view.WindowManager;
import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ScreenshotProtectionTest {
    private TestStaffApplication app;

    @Before public void setup() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue("Wake the test device", context.getSystemService(PowerManager.class).isInteractive());
        assertFalse("Unlock the test device", context.getSystemService(KeyguardManager.class).isKeyguardLocked());
        app = (TestStaffApplication) context.getApplicationContext();
        app.reset(true);
        await(() -> app.sessions().isAdmin());
    }

    @After public void cleanup() { if (app != null) app.reset(true); }

    private void await(java.util.function.BooleanSupplier condition) {
        long deadline = SystemClock.uptimeMillis() + 5000;
        while (!condition.getAsBoolean() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(20);
        assertTrue("Session transition completed", condition.getAsBoolean());
    }

    private static boolean secure(Window window) {
        return (window.getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0;
    }

    private void navigate(ActivityScenario<MainActivity> scenario, String destination, boolean protectedScreen) {
        scenario.onActivity(activity -> {
            new ViewModelProvider(activity).get(MainViewModel.class).selectNavigation(destination);
            assertTrue("Keep transitions protected until the new Fragment is displayed", secure(activity.getWindow()));
            activity.getSupportFragmentManager().executePendingTransactions();
            assertEquals(destination, protectedScreen, secure(activity.getWindow()));
        });
    }

    @Test public void ordinaryScreensAllowCaptureAndCredentialScreensRemainProtected() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> assertFalse(secure(activity.getWindow())));
            navigate(scenario, "orders", true); // The real board contains customer information.
            for (String destination : new String[]{"admin.timekeeping", "reservations", "settings.businessSettings",
                    "settings.restaurants", "settings.googleReviews", "settings.restaurantMenu", "settings.printer", "settings", "dashboard"}) {
                navigate(scenario, destination, false);
            }
            navigate(scenario, "settings.paypal", true);
            navigate(scenario, "settings.restaurantMenu", false);
            navigate(scenario, "settings.emailSmtp", true);
            navigate(scenario, "dashboard", false);
        }
    }

    @Test public void recreationAndLogoutKeepTheCorrectPolicy() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.recreate();
            scenario.onActivity(activity -> assertFalse(secure(activity.getWindow())));
            navigate(scenario, "settings.emailSmtp", true);
            scenario.recreate();
            scenario.onActivity(activity -> assertTrue(secure(activity.getWindow())));
            navigate(scenario, "settings.restaurantMenu", false);
            scenario.recreate();
            scenario.onActivity(activity -> assertFalse(secure(activity.getWindow())));
            scenario.onActivity(activity -> app.sessions().logout());
            await(() -> !app.sessions().isAdmin() && !app.sessions().state().busy);
            scenario.onActivity(activity -> {
                assertTrue(secure(activity.getWindow()));
                assertNull(activity.getSupportFragmentManager().findFragmentById(R.id.mainContent));
            });
        }
    }

    @Test public void loginAndUnknownScreensDefaultToProtected() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.getSupportFragmentManager().beginTransaction()
                        .replace(R.id.mainContent, new Fragment(R.layout.fragment_dashboard)).commitNow();
                assertTrue("Unclassified screens must remain protected", secure(activity.getWindow()));
            });
        }
        app.reset(false);
        await(() -> !app.sessions().isAdmin() && !app.sessions().state().busy);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> assertTrue("Login contains credentials", secure(activity.getWindow())));
        }
    }

    @Test public void childDialogWindowsFollowTheDisplayedScreen() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            navigate(scenario, "admin.timekeeping", false);
            assertDialogPolicy(scenario, false);
            navigate(scenario, "settings.restaurantMenu", false);
            assertDialogPolicy(scenario, false);
            navigate(scenario, "settings.paypal", true);
            assertDialogPolicy(scenario, true);
        }
    }

    private void assertDialogPolicy(ActivityScenario<MainActivity> scenario, boolean protectedScreen) {
        scenario.onActivity(activity -> {
            Fragment content = activity.getSupportFragmentManager().findFragmentById(R.id.mainContent);
            PolicyDialog dialog = new PolicyDialog();
            dialog.showNow(content.getChildFragmentManager(), "capture-policy.fixture");
            assertNotNull(dialog.requireDialog().getWindow());
            assertEquals(protectedScreen, secure(dialog.requireDialog().getWindow()));
            assertEquals(protectedScreen, secure(activity.getWindow()));
            dialog.dismiss();
            content.getChildFragmentManager().executePendingTransactions();
        });
    }

    public static final class PolicyDialog extends DialogFragment {
        @NonNull @Override public Dialog onCreateDialog(Bundle savedInstanceState) {
            return new android.app.AlertDialog.Builder(requireContext())
                    .setMessage("Fixture dialog").setPositiveButton(android.R.string.ok, null).create();
        }
    }
}
