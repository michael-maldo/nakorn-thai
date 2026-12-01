package dev.techlabs.staffplatform;

import android.content.res.Configuration;
import android.os.SystemClock;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.RootMatchers.isPlatformPopup;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.allOf;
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

    @Test public void displaysRoundedRatingInConfiguredOrientation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            String orientation = InstrumentationRegistry.getArguments().getString("expectedOrientation");
            if (orientation != null) scenario.onActivity(activity -> assertEquals(
                    orientation.equals("portrait") ? Configuration.ORIENTATION_PORTRAIT : Configuration.ORIENTATION_LANDSCAPE,
                    activity.getResources().getConfiguration().orientation));
            onView(withText("4.6")).check(matches(isDisplayed()));
            onView(withId(R.id.gr_feature)).check(matches(withEffectiveVisibility(Visibility.GONE)));
        }
    }

    @Test public void unavailableRatingShowsPlaceholder() {
        app.backend.google.hasRating = false;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            onView(allOf(withText("—"), isDescendantOfA(withId(R.id.gr_statistics)))).check(matches(isDisplayed()));
        }
    }

    @Test public void websiteTabSurvivesRecreationWithPublicationUnavailable() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openWorkspace(scenario);
            onView(withText("Website Display")).perform(click());
            await(() -> instrumentationHasText(app.getString(R.string.gr_public_pending)));
            scenario.recreate();
            onView(withText(R.string.gr_public_pending)).check(matches(withEffectiveVisibility(Visibility.VISIBLE)));
            onView(withText("Enable featured Google reviews")).check(doesNotExist());
        }
    }

    @Test public void searchAndRatingFilterUpdateTheReviewList() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            onView(allOf(isAssignableFrom(com.google.android.material.textfield.TextInputEditText.class),
                    isDescendantOfA(withId(R.id.gr_root)))).perform(replaceText("missing"));
            await(() -> instrumentationHasText(app.getString(R.string.gr_no_matches_page)));
            onView(withText("Filters and sort")).perform(click());
            onView(withText("Clear Filters")).perform(click());
            await(() -> instrumentationHasText("Test reviewer"));
            onView(withText("Filters and sort")).perform(click());
            onView(withContentDescription("Star rating")).perform(click());
            onView(withText("2 stars")).inRoot(isPlatformPopup()).perform(click());
            onView(withText("Apply")).perform(click());
            await(() -> instrumentationHasText(app.getString(R.string.gr_no_matches_page)));
            assertEquals(1, app.backend.google.pageRequests);
        }
    }

    @Test public void loadControlShowsProgressUntilPageArrives() {
        app.backend.google.release = new java.util.concurrent.CountDownLatch(1);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openWorkspace(scenario);
            onView(withId(R.id.gr_sync)).perform(click());
            await(() -> app.backend.google.pageRequests == 1);
            onView(withId(R.id.gr_sync)).check(matches(not(isEnabled())));
            onView(withText(R.string.gr_loading_page)).check(matches(withEffectiveVisibility(Visibility.VISIBLE)));
            app.backend.google.release.countDown();
            await(() -> instrumentationHasText("Test reviewer"));
            onView(withId(R.id.gr_sync)).check(matches(isEnabled()));
        } finally {
            app.backend.google.release.countDown();
        }
    }

    @Test public void nextPageReplacesContentAndResumeDoesNotFetch() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            onView(withText(R.string.gr_next_page)).perform(scrollTo(), click());
            await(() -> instrumentationHasText("Second reviewer"));
            onView(withText("Test reviewer")).check(doesNotExist());
            onView(withText(R.string.gr_next_page)).check(doesNotExist());
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            onView(withText("Second reviewer")).check(doesNotExist());
            assertEquals(2, app.backend.google.pageRequests);
        }
    }

    @Test public void expiryClearsPageRatingAndNeverFetchesInBackground() {
        app.backend.google.displayForMs = 1200;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            await(() -> instrumentationHasText(app.getString(R.string.gr_page_expired)));
            onView(withText("4.6")).check(doesNotExist());
            onView(withText("Test reviewer")).check(doesNotExist());
            assertEquals(1, app.backend.google.pageRequests);
        }
    }

    @Test public void distinguishesEmptyPagesFromProviderErrors() {
        app.backend.google.empty = true;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openWorkspace(scenario);
            onView(withId(R.id.gr_sync)).perform(click());
            await(() -> instrumentationHasText(app.getString(R.string.gr_no_reviews_page)));
            app.backend.google.failPage = true;
            onView(withId(R.id.gr_sync)).perform(click());
            await(() -> instrumentationHasText("Could not load that page. Wait briefly, then load reviews again."));
            onView(withText(R.string.gr_no_reviews_page)).check(doesNotExist());
        }
    }

    @Test public void nonAdminCannotEnterGoogleReviews() {
        app.reset(false);
        await(() -> !app.sessions().state().busy);
        app.backend.role = "FOH";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            app.sessions().login("test-admin", "test-password");
            await(() -> !app.sessions().state().busy);
            onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
            onView(withContentDescription("Google Reviews")).check(doesNotExist());
            assertEquals(0, app.backend.google.reads);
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
        openWorkspace(scenario);
        onView(withId(R.id.gr_sync)).perform(click());
        await(() -> instrumentationHasText("Test reviewer"));
    }

    private void openWorkspace(ActivityScenario<MainActivity> scenario) {
        openNavigation();
        scenario.onActivity(activity -> {
            MainViewModel shell = new ViewModelProvider(activity).get(MainViewModel.class);
            if (activity.getResources().getConfiguration().screenWidthDp < 600
                    && Boolean.TRUE.equals(shell.getSidebarExpanded().getValue())) shell.toggleSidebar();
        });
        await(() -> instrumentationHasText(app.getString(R.string.gr_snapshot_unavailable)));
        assertEquals(0, app.backend.google.pageRequests);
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
