package dev.techlabs.staffplatform;

import android.content.res.Configuration;
import android.os.SystemClock;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import java.util.function.BooleanSupplier;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.RootMatchers.isPlatformPopup;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class TestimonialUiTest {
    private TestStaffApplication app;

    @Before public void setup() {
        app = (TestStaffApplication) InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getApplicationContext();
        app.reset(true);
        await(() -> app.sessions().isAdmin());
    }

    @Test public void consentSelectionPreviewSettingsAndWithdrawalSurviveRecreation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            String orientation = InstrumentationRegistry.getArguments().getString("expectedOrientation");
            if (orientation != null) scenario.onActivity(activity -> assertEquals(
                    orientation.equals("portrait") ? Configuration.ORIENTATION_PORTRAIT : Configuration.ORIENTATION_LANDSCAPE,
                    activity.getResources().getConfiguration().orientation));
            onView(withContentDescription("Settings")).perform(click());
            onView(withContentDescription("Testimonials")).perform(scrollTo(), click());
            await(() -> exists("No customer testimonials recorded."));
            onView(withId(R.id.testimonialOpenForm)).perform(scrollTo(), click());
            fill(R.id.testimonialWording, "Synthetic testimonial supplied for the UI test.");
            fill(R.id.testimonialName, "Fixture Guest");
            fill(R.id.testimonialReference, "CASE-42");
            fill(R.id.testimonialGranted, "2026-11-30");
            fill(R.id.testimonialUntil, "2027-06-01");
            onView(withId(R.id.testimonialDirect)).perform(scrollTo(), click());
            onView(withId(R.id.testimonialCreate)).perform(scrollTo(), click());
            assertEquals(1, app.backend.testimonials.requests);
            onView(withId(R.id.testimonialPermission)).perform(scrollTo(), click());
            onView(withId(R.id.testimonialCreate)).perform(scrollTo(), click());
            await(() -> exists("Direct customer · Permission through 2027-06-01"));
            onView(withContentDescription("Preview testimonial for Fixture Guest")).perform(scrollTo(), click());
            assertTrue(exists("Fixture Guest"));
            onView(withText("Close")).perform(click());
            onView(withContentDescription("Select for Fixture Guest")).perform(scrollTo(), click());
            await(() -> exists("Selected for homepage"));
            onView(withContentDescription("Deselect for Fixture Guest")).perform(scrollTo(), click());
            await(() -> exists("Outside homepage selection"));
            onView(withContentDescription("Select for Fixture Guest")).perform(scrollTo(), click());
            await(() -> exists("Selected for homepage"));
            onView(withId(R.id.testimonialPreview)).perform(scrollTo(), click());
            onView(withText("Homepage collection")).check(matches(isDisplayed()));
            onView(withText("Close")).perform(click());

            onView(withId(R.id.testimonialMaximum)).perform(scrollTo(), click());
            onView(withText("9")).inRoot(isPlatformPopup()).perform(click());
            onView(withId(R.id.testimonialOrder)).perform(scrollTo(), click());
            onView(withText("Rotate daily")).inRoot(isPlatformPopup()).perform(click());
            onView(withId(R.id.testimonialEnabled)).perform(scrollTo(), click());
            onView(withId(R.id.testimonialSaveSettings)).perform(scrollTo(), click());
            await(() -> app.backend.testimonials.requests >= 6);
            scenario.recreate();
            await(() -> exists("Selected for homepage"));
            onView(withId(R.id.testimonialEnabled)).check(matches(isChecked()));
            onView(withId(R.id.testimonialEnabled)).perform(scrollTo(), click());
            onView(withId(R.id.testimonialSaveSettings)).perform(scrollTo(), click());
            await(() -> app.backend.testimonials.requests >= 8);
            onView(withContentDescription("Withdraw permission for Fixture Guest")).perform(scrollTo(), click());
            onView(withText("Confirm")).perform(click());
            await(() -> exists("Direct customer · Permission withdrawn"));
            onView(withContentDescription("Select for Fixture Guest")).check(doesNotExist());
            onView(withId(R.id.testimonialEnabled)).check(matches(not(isChecked())));
        }
    }

    @Test public void nonAdminCannotAccessTestimonials() {
        app.reset(false);
        await(() -> !app.sessions().state().busy);
        app.backend.role = "FOH";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            app.sessions().login("test-admin", "test-password");
            await(() -> !app.sessions().state().busy);
            onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
            onView(withId(R.id.testimonialRoot)).check(doesNotExist());
            assertEquals(0, app.backend.testimonials.requests);
        }
    }

    private static void fill(int id, String value) {
        onView(withId(id)).perform(scrollTo(), replaceText(value), closeSoftKeyboard());
    }

    private static boolean exists(String text) {
        try { onView(withText(text)).check(matches(withEffectiveVisibility(Visibility.VISIBLE))); return true; }
        catch (AssertionError | androidx.test.espresso.NoMatchingViewException missing) { return false; }
    }

    private static void await(BooleanSupplier condition) {
        long deadline = SystemClock.uptimeMillis() + 6000;
        while (!condition.getAsBoolean() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(30);
        assertTrue(condition.getAsBoolean());
    }
}
