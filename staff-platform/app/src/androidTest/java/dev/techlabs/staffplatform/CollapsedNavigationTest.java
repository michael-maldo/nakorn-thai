package dev.techlabs.staffplatform;

import android.widget.LinearLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.core.app.ActivityScenario;
import android.app.KeyguardManager;
import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.InputStream;
import java.io.IOException;
import org.junit.Before;
import dev.techlabs.staffplatform.features.dashboard.DashboardFragment;
import dev.techlabs.staffplatform.features.orders.OrdersFragment;
import dev.techlabs.staffplatform.features.settings.SettingsFragment;
import androidx.lifecycle.ViewModelProvider;
import dev.techlabs.staffplatform.navigation.NavigationItem;
import dev.techlabs.staffplatform.navigation.SidebarRenderer;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class CollapsedNavigationTest {
    private String originalUserRotation;

    @Before public void prepareInteractiveDevice() throws IOException {
        // Readiness only: the operator must wake and unlock the device before testing.
        originalUserRotation = runDeviceCommand("wm user-rotation").trim();
        assertTrue("Unexpected rotation setting: " + originalUserRotation,
                originalUserRotation.matches("free|lock [0-3]"));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        // WindowManager can apply dismissal asynchronously. Wait only for device
        // readiness, with a deadline; do not delay or retry application assertions.
        long deadline = android.os.SystemClock.uptimeMillis() + 5000;
        while ((!power.isInteractive() || keyguard.isKeyguardLocked())
                && android.os.SystemClock.uptimeMillis() < deadline) {
            android.os.SystemClock.sleep(50);
        }
        assertTrue("Turn on the tablet screen before running connected UI tests",
                power.isInteractive());
        assertFalse("Unlock the tablet manually: connected UI tests cannot bypass a secure lock",
                keyguard.isKeyguardLocked());
    }

    @org.junit.After public void restoreDeviceRotation() throws IOException {
        if (originalUserRotation != null && originalUserRotation.matches("free|lock [0-3]")) {
            runDeviceCommand("wm user-rotation " + originalUserRotation);
        }
    }

    private static String runDeviceCommand(String command) throws IOException {
        ParcelFileDescriptor descriptor = InstrumentationRegistry.getInstrumentation()
                .getUiAutomation().executeShellCommand(command);
        // Drain the pipe so the command has completed before checking device state.
        try (InputStream output = new ParcelFileDescriptor.AutoCloseInputStream(descriptor)) {
            java.io.ByteArrayOutputStream result = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int count;
            while ((count = output.read(buffer)) != -1) {
                result.write(buffer, 0, count);
            }
            return result.toString(java.nio.charset.StandardCharsets.UTF_8.name());
        }
    }

    @Test public void chevronsFollowMenuStateAcrossRotationAndRailMode() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            checkChevron("Dashboard", 0);
            checkChevron("Settings", R.drawable.ic_chevron_right);
            for (int i = 0; i < 2; i++) {
                clickChevron("Settings");
                checkChevron("Settings", R.drawable.ic_expand_more);
                checkChevron("Business Settings", 0);
                clickChevron("Settings");
                checkChevron("Settings", R.drawable.ic_chevron_right);
            }
            // The label area must still trigger exactly the same toggle.
            onView(withContentDescription("Settings")).perform(click());
            checkChevron("Settings", R.drawable.ic_expand_more);
            rotateDisplay(scenario, android.content.res.Configuration.ORIENTATION_LANDSCAPE);
            checkChevron("Settings", R.drawable.ic_expand_more);
            scenario.recreate();
            checkChevron("Settings", R.drawable.ic_expand_more);
            // Verify the selected parent's arrow uses the same white tint as its label.
            scenario.onActivity(activity -> new ViewModelProvider(activity).get(MainViewModel.class)
                    .selectNavigation("settings"));
            checkChevron("Settings", R.drawable.ic_expand_more);
            java.util.List<NavigationItem> definitions =
                    dev.techlabs.staffplatform.navigation.NavigationProvider.getSidebarItems();
            NavigationItem settings = definitions.stream()
                    .filter(item -> item.getId().equals("settings")).findFirst()
                    .orElseThrow(AssertionError::new);
            String lastTitle = settings.getChildren().get(settings.getChildren().size() - 1).getTitle();
            onView(withContentDescription(lastTitle)).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo(), click());
            checkChevron(lastTitle, 0);
            onView(withContentDescription("Settings")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo());
            checkChevron("Settings", R.drawable.ic_expand_more);
            onView(withId(R.id.menuToggleButton)).perform(click());
            checkChevron("Settings", 0);
            onView(withContentDescription("Settings")).check((row, error) -> {
                if (error != null) throw error;
                android.view.View icon = row.findViewById(R.id.navIcon);
                assertEquals(android.view.View.VISIBLE, icon.getVisibility());
                assertTrue(icon.getRight() <= row.getWidth() - row.getPaddingRight());
            });
            onView(withContentDescription("Settings")).perform(click());
            checkChevron("Business Settings", 0);
            pressBack();
            onView(withId(R.id.menuToggleButton)).perform(click());
            checkChevron("Settings", R.drawable.ic_expand_more);
            rotateDisplay(scenario, android.content.res.Configuration.ORIENTATION_PORTRAIT);
            checkChevron("Settings", R.drawable.ic_expand_more);
        }
    }

    @Test public void chevronsSupportIndependentParentsAndNestedScrollableChildren() {
        java.util.List<NavigationItem> children = new java.util.ArrayList<>();
        children.add(new NavigationItem("nested", "Nested", 0,
                Collections.singletonList(new NavigationItem("deep", "Deep leaf", 0))));
        for (int i = 0; i < 20; i++) {
            children.add(new NavigationItem("leaf-" + i, "Extra " + i, 0));
        }
        java.util.List<NavigationItem> definitions = java.util.Arrays.asList(
                new NavigationItem("alpha", "Alpha", R.drawable.ic_settings, children),
                new NavigationItem("beta", "Beta", R.drawable.ic_orders,
                        Collections.singletonList(new NavigationItem("beta-leaf", "Beta leaf", 0))));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                MainViewModel model = new ViewModelProvider(activity).get(MainViewModel.class);
                LinearLayout container = activity.findViewById(R.id.navigationContainer);
                SidebarRenderer.OnNavigationClick callbacks = new SidebarRenderer.OnNavigationClick() {
                    @Override public void onNavigate(String id) { model.selectNavigation(id); }
                    @Override public void onToggleMenu(String id) { model.toggleMenu(id); }
                };
                Runnable render = () -> SidebarRenderer.render(activity, container, definitions,
                        model.getExpandedMenus().getValue(), model.getSelectedNavigation().getValue(),
                        Boolean.TRUE.equals(model.getSidebarExpanded().getValue()), callbacks);
                model.getExpandedMenus().observe(activity, ignored -> render.run());
                model.getSelectedNavigation().observe(activity, ignored -> render.run());
            });
            checkChevron("Alpha", R.drawable.ic_chevron_right);
            checkChevron("Beta", R.drawable.ic_chevron_right);
            clickChevron("Alpha");
            checkChevron("Nested", R.drawable.ic_chevron_right);
            clickChevron("Nested");
            checkChevron("Nested", R.drawable.ic_expand_more);
            checkChevron("Deep leaf", 0);
            clickChevron("Beta");
            checkChevron("Beta", R.drawable.ic_expand_more);
            onView(withContentDescription("Beta leaf")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo(), click());
            onView(withContentDescription("Beta leaf")).check(matches(isSelected()));
            onView(withContentDescription("Alpha")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo());
            checkChevron("Alpha", R.drawable.ic_expand_more);
            checkChevron("Nested", R.drawable.ic_expand_more);
            clickChevron("Alpha");
            checkChevron("Alpha", R.drawable.ic_chevron_right);
            checkChevron("Beta", R.drawable.ic_expand_more);
            clickChevron("Alpha");
            checkChevron("Nested", R.drawable.ic_expand_more);
            onView(withContentDescription("Extra 19")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo(), click());
            onView(withContentDescription("Extra 19")).check(matches(isSelected()));
        }
    }

    private static void clickChevron(String title) {
        onView(withContentDescription(title)).perform(
                androidx.test.espresso.action.ViewActions.scrollTo());
        onView(org.hamcrest.Matchers.allOf(withId(R.id.navChevron),
                isDescendantOfA(withContentDescription(title)))).perform(click());
    }

    private static void checkChevron(String title, int expectedResource) {
        onView(withContentDescription(title)).check((row, error) -> {
            if (error != null) throw error;
            android.widget.ImageView arrow = row.findViewById(R.id.navChevron);
            assertNotNull(arrow);
            if (expectedResource == 0) {
                assertEquals(android.view.View.GONE, arrow.getVisibility());
                return;
            }
            assertEquals(android.view.View.VISIBLE, arrow.getVisibility());
            assertTrue("Chevron forwards clicks to the row", arrow.isClickable());
            assertFalse(arrow.isFocusable());
            android.widget.TextView label = row.findViewById(R.id.navLabel);
            // Match the drawable loader and color-filter API used by the renderer.
            androidx.appcompat.widget.AppCompatImageView expectedImage =
                    new androidx.appcompat.widget.AppCompatImageView(row.getContext());
            expectedImage.setImageResource(expectedResource);
            expectedImage.setColorFilter(label.getCurrentTextColor());
            int width = arrow.getWidth();
            int height = arrow.getHeight();
            assertTrue(width > 0 && height > 0);
            expectedImage.setScaleType(arrow.getScaleType());
            expectedImage.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY));
            expectedImage.layout(0, 0, width, height);
            android.graphics.Bitmap actualPixels = android.graphics.Bitmap.createBitmap(
                    width, height, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Bitmap expectedPixels = android.graphics.Bitmap.createBitmap(
                    width, height, android.graphics.Bitmap.Config.ARGB_8888);
            // Render both ImageViews at their measured size, including their image matrices.
            arrow.draw(new android.graphics.Canvas(actualPixels));
            expectedImage.draw(new android.graphics.Canvas(expectedPixels));
            assertTrue("Wrong chevron direction or tint for " + title,
                    actualPixels.sameAs(expectedPixels));
            actualPixels.recycle();
            expectedPixels.recycle();
            assertTrue("Arrow overlaps label", arrow.getLeft() >= label.getRight());
            assertTrue("Arrow exceeds row bounds",
                    arrow.getRight() <= row.getWidth() - row.getPaddingRight());
        });
    }

    @Test public void settingsChildrenRemainReachableAcrossOrientationChanges() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withContentDescription("Settings")).perform(click());
            onView(withContentDescription("Business Settings")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo(), click());
            onView(withContentDescription("Business Settings")).check(matches(isSelected()));
            // Close the branch before rotation to test a new landscape click too.
            onView(withContentDescription("Settings")).perform(click());
            rotateDisplay(scenario, android.content.res.Configuration.ORIENTATION_LANDSCAPE);
            onView(withContentDescription("Settings")).perform(click());
            scenario.onActivity(activity -> {
                MainViewModel model = new ViewModelProvider(activity).get(MainViewModel.class);
                assertTrue("Landscape click must expand Settings",
                        model.getExpandedMenus().getValue().contains("settings"));
                assertEquals("settings.businessSettings", model.getSelectedNavigation().getValue());
            });
            onView(withContentDescription("Printer")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo(), click());
            onView(withContentDescription("Printer")).check(matches(isSelected()));
            onView(withId(R.id.menuToggleButton)).perform(click());
            onView(withContentDescription("Settings")).check(matches(isSelected()));
            onView(withContentDescription("Settings")).perform(click());
            onView(withContentDescription("Business Settings")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo(), click());
            scenario.onActivity(activity -> {
                MainViewModel model = new ViewModelProvider(activity).get(MainViewModel.class);
                assertEquals(Boolean.FALSE, model.getSidebarExpanded().getValue());
                assertEquals("settings.businessSettings", model.getSelectedNavigation().getValue());
                assertTrue(model.getExpandedMenus().getValue().contains("settings"));
            });
            rotateDisplay(scenario, android.content.res.Configuration.ORIENTATION_PORTRAIT);
            onView(withContentDescription("Settings")).check(matches(isSelected()));
            onView(withId(R.id.menuToggleButton)).perform(click());
            onView(withContentDescription("Printer")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo(), click());
            onView(withContentDescription("Printer")).check(matches(isSelected()));
            onView(withContentDescription("Dashboard")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo(), click());
            scenario.onActivity(activity -> {
                activity.getSupportFragmentManager().executePendingTransactions();
                assertTrue(activity.getSupportFragmentManager().findFragmentById(R.id.mainContent)
                        instanceof DashboardFragment);
            });
        }
    }

    private static void rotateDisplay(ActivityScenario<MainActivity> scenario, int expected) {
        java.util.concurrent.atomic.AtomicInteger rotation = new java.util.concurrent.atomic.AtomicInteger(-1);
        scenario.onActivity(activity -> {
            if (activity.getResources().getConfiguration().orientation != expected) {
                rotation.set((activity.getWindow().getDecorView().getDisplay().getRotation() + 1) % 4);
            }
        });
        try {
            if (rotation.get() >= 0) runDeviceCommand("wm user-rotation lock " + rotation.get());
            long deadline = android.os.SystemClock.uptimeMillis() + 10000;
            java.util.concurrent.atomic.AtomicBoolean ready = new java.util.concurrent.atomic.AtomicBoolean();
            do {
                // Inspect the resumed Activity rather than accessing an obsolete
                // scenario instance while configuration recreation is in flight.
                // This also handles an orientation update without a new resume event.
                InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                    ready.set(false);
                    for (android.app.Activity activity :
                            androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                                    .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)) {
                        if (activity instanceof MainActivity && activity.hasWindowFocus()
                                && activity.getResources().getConfiguration().orientation == expected) {
                            ready.set(true);
                        }
                    }
                });
                if (ready.get()) {
                    InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(500, 5000);
                    return;
                }
                android.os.SystemClock.sleep(50);
            } while (android.os.SystemClock.uptimeMillis() < deadline);
            fail("Activity did not become interactive in orientation " + expected);
        } catch (IOException exception) {
            throw new AssertionError("Could not rotate test display", exception);
        } catch (java.util.concurrent.TimeoutException exception) {
            throw new AssertionError("Window did not settle after rotation", exception);
        }
    }

    @Test public void selectionAndExpandedMenusSurviveRecreation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withContentDescription("Settings")).perform(click());
            onView(withContentDescription("Business Settings")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo(), click());
            onView(withContentDescription("Business Settings")).check(matches(isSelected()));
            onView(withContentDescription("Settings")).check((view, error) -> {
                if (error != null) throw error;
                assertTrue(view.isActivated());
                assertFalse(view.isSelected());
            });
            onView(withId(R.id.menuToggleButton)).perform(click());
            onView(withContentDescription("Settings")).check(matches(isSelected()));
            onView(withContentDescription("Settings")).perform(click());
            onView(withContentDescription("Printer")).perform(click());
            scenario.recreate();
            onView(withContentDescription("Settings")).check(matches(isSelected()));
            scenario.onActivity(activity -> {
                MainViewModel model = new ViewModelProvider(activity).get(MainViewModel.class);
                assertEquals("settings.printer", model.getSelectedNavigation().getValue());
                assertEquals(Boolean.FALSE, model.getSidebarExpanded().getValue());
                assertTrue(model.getExpandedMenus().getValue().contains("settings"));
            });
            onView(withId(R.id.menuToggleButton)).perform(click());
            onView(withContentDescription("Printer")).perform(
                    androidx.test.espresso.action.ViewActions.scrollTo());
            onView(withContentDescription("Printer")).check(matches(isSelected()));
        }
    }

    @Test public void existingFragmentMappingsStillWork() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.getSupportFragmentManager().executePendingTransactions();
                assertTrue(activity.getSupportFragmentManager().findFragmentById(R.id.mainContent)
                        instanceof DashboardFragment);
                MainViewModel model = new ViewModelProvider(activity).get(MainViewModel.class);
                model.selectNavigation("orders");
                activity.getSupportFragmentManager().executePendingTransactions();
                assertTrue(activity.getSupportFragmentManager().findFragmentById(R.id.mainContent)
                        instanceof OrdersFragment);
                model.selectNavigation("settings");
                activity.getSupportFragmentManager().executePendingTransactions();
                assertTrue(activity.getSupportFragmentManager().findFragmentById(R.id.mainContent)
                        instanceof SettingsFragment);
                model.selectNavigation("dashboard");
                activity.getSupportFragmentManager().executePendingTransactions();
                assertTrue(activity.getSupportFragmentManager().findFragmentById(R.id.mainContent)
                        instanceof DashboardFragment);
            });
        }
    }

    @Test public void collapsedDeepSelectionHighlightsRootAndPreservesMenus() {
        NavigationItem leaf = new NavigationItem("deep-leaf", "Deep destination", 0);
        NavigationItem branch = new NavigationItem("branch", "Nested branch", 0,
                Collections.singletonList(leaf));
        NavigationItem root = new NavigationItem("root", "Flyout root",
                R.drawable.ic_orders, Collections.singletonList(branch));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                MainViewModel model = new ViewModelProvider(activity).get(MainViewModel.class);
                model.toggleMenu("orders");
                model.toggleSidebar();
                LinearLayout container = activity.findViewById(R.id.navigationContainer);
                SidebarRenderer.render(activity, container, Collections.singletonList(root),
                        model.getExpandedMenus().getValue(), model.getSelectedNavigation().getValue(),
                        false, new SidebarRenderer.OnNavigationClick() {
                            @Override public void onNavigate(String id) { model.selectNavigation(id); }
                            @Override public void onToggleMenu(String id) { fail("Collapsed click toggled menu"); }
                        });
            });
            onView(withContentDescription("Flyout root")).perform(click());
            onView(withContentDescription("Nested branch")).perform(click());
            onView(withContentDescription("Deep destination")).check(matches(isDisplayed()));
            onView(withText("‹ Back · Nested branch")).perform(click());
            onView(withContentDescription("Nested branch")).perform(click());
            onView(withContentDescription("Deep destination")).perform(click());
            onView(withContentDescription("Deep destination"))
                    .check(androidx.test.espresso.assertion.ViewAssertions.doesNotExist());
            scenario.onActivity(activity -> {
                MainViewModel model = new ViewModelProvider(activity).get(MainViewModel.class);
                assertEquals("deep-leaf", model.getSelectedNavigation().getValue());
                assertEquals(Boolean.FALSE, model.getSidebarExpanded().getValue());
                assertTrue(model.getExpandedMenus().getValue().contains("orders"));
                // MainActivity owns the production tree. Render the same synthetic
                // deep tree again to verify its root styling after selection.
                LinearLayout container = activity.findViewById(R.id.navigationContainer);
                SidebarRenderer.render(activity, container, Collections.singletonList(root),
                        model.getExpandedMenus().getValue(), model.getSelectedNavigation().getValue(),
                        false, new SidebarRenderer.OnNavigationClick() {
                            @Override public void onNavigate(String id) { model.selectNavigation(id); }
                            @Override public void onToggleMenu(String id) { fail("Collapsed click toggled menu"); }
                        });
            });
            onView(withContentDescription("Flyout root")).check(matches(isSelected()));
        }
    }
}
