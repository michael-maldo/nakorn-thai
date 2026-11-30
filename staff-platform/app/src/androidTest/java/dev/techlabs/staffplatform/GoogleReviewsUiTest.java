package dev.techlabs.staffplatform;

import android.os.SystemClock;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class GoogleReviewsUiTest {
    private TestStaffApplication app;

    @Before public void setup() {
        app = (TestStaffApplication) InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getApplicationContext();
        app.reset(true);
        await(() -> app.sessions().isAdmin());
    }

    @After public void cleanup() { app.reset(true); }

    @Test public void collapsedSidebarCanOpenGoogleReviews() {
        app.backend.google.state = "DISCONNECTED";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.menuToggleButton)).perform(click());
            onView(withContentDescription("Settings")).perform(click());
            onView(withContentDescription("Google Reviews")).perform(scrollTo(), click());
            await(() -> app.backend.google.reads > 0);
            onView(withText("Connect Google Business Profile")).perform(scrollTo()).check(matches(isDisplayed()));
            scenario.onActivity(activity -> assertEquals(Boolean.FALSE, new ViewModelProvider(activity)
                    .get(MainViewModel.class).getSidebarExpanded().getValue()));
        }
    }

    @Test public void setupDiagnosticCanBeRetriedWithoutLeavingConnectionTab() {
        app.backend.google.state = "DISCONNECTED";
        app.backend.google.configurationStatus = "MISSING_OAUTH_SETTINGS";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openNavigation();
            await(() -> instrumentationHasText("Setup required"));
            onView(withText(R.string.gr_connect_action)).check(matches(not(isEnabled())));
            onView(withId(R.id.gr_statistics)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            app.backend.google.configurationStatus = "READY";
            onView(withText(R.string.gr_retry_configuration)).perform(scrollTo(), click());
            await(() -> instrumentationHasText("Not connected"));
            onView(withText(R.string.gr_connect_action)).check(matches(isEnabled()));
        }
    }

    @Test public void rejectsMissingFeatureRouteWithoutDiscardingVerifiedStaffSession() {
        app.backend.google.statusCode = 401;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openNavigation();
            await(() -> instrumentationHasText("Backend unavailable"));
            onView(withText(R.string.gr_diag_route_unauthorized)).check(matches(withEffectiveVisibility(Visibility.VISIBLE)));
            assertTrue(app.sessions().isAdmin());
        }
    }

    @Test public void publicationShowsSavingRollsBackOnFailureAndCanRetry() {
        app.backend.google.failPublication = true;
        app.backend.google.saving = new CountDownLatch(1);
        app.backend.google.release = new CountDownLatch(1);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            onView(withId(R.id.gr_feature)).perform(scrollTo(), click());
            await(() -> app.backend.google.saving.getCount() == 0);
            onView(withText("Saving…")).check(matches(isDisplayed()));
            app.backend.google.release.countDown();
            await(() -> instrumentationHasText("Save failed · Try again"));
            onView(withId(R.id.gr_feature)).check(matches(not(isChecked())));
            app.backend.google.failPublication = false;
            onView(withId(R.id.gr_feature)).perform(scrollTo(), click());
            await(() -> app.backend.google.featured && instrumentationHasText("Featured on website"));
            onView(withId(R.id.gr_feature)).check(matches(isChecked()));
        }
    }

    @Test public void websiteTabSurvivesRecreationAndOpensFeaturedFilter() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            onView(withText("Website Display")).perform(click());
            await(() -> instrumentationHasText("No featured reviews selected"));
            scenario.recreate();
            onView(withText("Manage Featured Reviews")).perform(scrollTo(), click());
            await(() -> app.backend.google.lastQuery.contains("publication=featured"));
            onView(withText("No reviews match the current filters.")).perform(scrollTo()).check(matches(isDisplayed()));
        }
    }

    @Test public void signedOutSessionCannotOpenGoogleReviews() {
        app.reset(false);
        await(() -> !app.sessions().state().busy);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.gr_root)).check(doesNotExist());
            assertEquals(0, app.backend.google.reads);
        }
    }

    private void open(ActivityScenario<MainActivity> scenario) {
        openNavigation();
        scenario.onActivity(activity -> {
            MainViewModel shell = new ViewModelProvider(activity).get(MainViewModel.class);
            if (activity.getResources().getConfiguration().screenWidthDp < 600
                    && Boolean.TRUE.equals(shell.getSidebarExpanded().getValue())) shell.toggleSidebar();
        });
        await(() -> app.backend.google.lastQuery.contains("sort=newest"));
        await(() -> instrumentationHasText("Test reviewer"));
    }

    private void openNavigation() {
        onView(withContentDescription("Settings")).perform(click());
        onView(withContentDescription("Google Reviews")).perform(scrollTo(), click());
    }

    private static boolean instrumentationHasText(String text) {
        try { onView(withText(text)).check(matches(withEffectiveVisibility(Visibility.VISIBLE))); return true; }
        catch (AssertionError | androidx.test.espresso.NoMatchingViewException missing) { return false; }
    }

    private static void await(BooleanSupplier condition) {
        long deadline = SystemClock.uptimeMillis() + 6000;
        while (!condition.getAsBoolean() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(30);
        assertTrue(condition.getAsBoolean());
    }
}
