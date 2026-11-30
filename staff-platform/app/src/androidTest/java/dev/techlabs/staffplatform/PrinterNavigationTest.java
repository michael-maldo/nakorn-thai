package dev.techlabs.staffplatform;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.ParcelFileDescriptor;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.features.printer.PrinterFragment;
import dev.techlabs.staffplatform.features.dashboard.DashboardFragment;
import dev.techlabs.staffplatform.features.orders.OrdersFragment;
import dev.techlabs.staffplatform.features.settings.SettingsFragment;
import dev.techlabs.staffplatform.printing.connection.*;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import dev.techlabs.staffplatform.printing.ui.PrinterManagementViewModel;
import java.io.*;
import dev.techlabs.staffplatform.printing.auth.TestPrinterAuthorization;
import dev.techlabs.staffplatform.printing.ui.TestPrinterViewModels;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PrinterNavigationTest {
    private String rotation;
    private SharedPreferences preferences;
    private Context storageContext;
    private final AtomicInteger opens = new AtomicInteger();
    private final AtomicInteger sends = new AtomicInteger();

    @Before public void setup() throws Exception {
        // Require an awake, unlocked device; never change device lock state.
        rotation = shell("wm user-rotation").trim();
        assertTrue(rotation.matches("free|lock [0-3]"));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        await(() -> context.getSystemService(android.os.PowerManager.class).isInteractive()
                && !context.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked());
        preferences = context.getSharedPreferences("printer-test-" + UUID.randomUUID(), Context.MODE_PRIVATE);
        storageContext = new ContextWrapper(context) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return preferences;
            }
        };
    }

    @After public void cleanup() throws Exception {
        if (rotation != null && rotation.matches("free|lock [0-3]")) shell("wm user-rotation " + rotation);
        if (preferences != null) preferences.edit().clear().commit();
    }

    @Test public void printerRoutesFromExpandedAndCollapsedMenusInBothOrientations() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            for (int orientation : new int[]{Configuration.ORIENTATION_PORTRAIT, Configuration.ORIENTATION_LANDSCAPE}) {
                rotate(scenario, orientation);
                scenario.onActivity(a -> {
                    MainViewModel shell = new ViewModelProvider(a).get(MainViewModel.class);
                    if (!Boolean.TRUE.equals(shell.getSidebarExpanded().getValue())) shell.toggleSidebar();
                    if (!shell.getExpandedMenus().getValue().contains("settings")) shell.toggleMenu("settings");
                    shell.selectNavigation("dashboard");
                });
                onView(withContentDescription("Printer")).perform(scrollTo(), click());
                checkPrinter(scenario);
                scenario.recreate();
                checkPrinter(scenario);
                scenario.onActivity(a -> new ViewModelProvider(a).get(MainViewModel.class).selectNavigation("orders"));
                onView(withId(R.id.menuToggleButton)).perform(click());
                onView(withContentDescription("Settings")).perform(scrollTo(), click());
                onView(withContentDescription("Printer")).perform(scrollTo(), click());
                checkPrinter(scenario);
                scenario.onActivity(a -> {
                    MainViewModel shell = new ViewModelProvider(a).get(MainViewModel.class);
                    assertEquals(Boolean.FALSE, shell.getSidebarExpanded().getValue());
                    assertTrue(shell.getExpandedMenus().getValue().contains("settings"));
                    for (String id : Arrays.asList("orders", "settings", "dashboard")) {
                        shell.selectNavigation(id);
                        a.getSupportFragmentManager().executePendingTransactions();
                        Class<?> expected = id.equals("orders") ? OrdersFragment.class
                                : id.equals("settings") ? SettingsFragment.class : DashboardFragment.class;
                        assertTrue(expected.isInstance(a.getSupportFragmentManager().findFragmentById(R.id.mainContent)));
                    }
                });
            }
        }
    }

    @Test public void configurationAndUnsavedDraftSurviveRecreationAndFreshViewModel() {
        AtomicReference<PrinterManagementViewModel> retained = new AtomicReference<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            installFake(scenario, retained, true);
            openPrinter(scenario);
            awaitReady(retained.get());
            onView(withId(R.id.addPrinter)).perform(scrollTo(), click());
            onView(withId(R.id.printerName)).perform(scrollTo(), replaceText("Kitchen regression"));
            onView(withId(R.id.printerEndpoint)).perform(scrollTo(), replaceText("192.0.2.10"), androidx.test.espresso.action.ViewActions.closeSoftKeyboard());
            scenario.recreate();
            onView(withId(R.id.printerName)).check(matches(withText("Kitchen regression")));
            onView(withId(R.id.printerEndpoint)).check(matches(withText("192.0.2.10")));
            scenario.onActivity(a -> assertSame(retained.get(),
                    new ViewModelProvider(a).get(PrinterManagementViewModel.class)));
            onView(withId(R.id.savePrinter)).perform(scrollTo(), click());
            awaitReady(retained.get());
            await(() -> retained.get().profiles.getValue().size() == 1);
            assertEquals("Kitchen regression",
                    new PrinterConfigurationRepository(storageContext).load().get(0).name);
            assertEquals(0, opens.get());
        }
        AtomicReference<PrinterManagementViewModel> fresh = new AtomicReference<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            installFake(scenario, fresh, true);
            openPrinter(scenario);
            awaitReady(fresh.get());
            assertNotSame(retained.get(), fresh.get());
            await(() -> fresh.get().profiles.getValue().size() == 1);
            onView(withText("Edit")).perform(scrollTo(), click());
            onView(withId(R.id.printerName)).check(matches(withText("Kitchen regression")));
            onView(withId(R.id.printerEndpoint)).check(matches(withText("192.0.2.10")));
            assertEquals(0, opens.get()); assertEquals(0, sends.get());
        }
    }

    @Test public void diagnosticsUseFakeTransportAndRetainResultAfterRecreation() {
        PrinterProfile p = new PrinterProfile();
        p.name = "Fake printer"; p.endpoint = "192.0.2.10";
        p.driver = "escpos"; p.compatibilityConfirmed = true;
        new PrinterConfigurationRepository(storageContext, new TestPrinterAuthorization(true)).save(Collections.singletonList(p));
        AtomicReference<PrinterManagementViewModel> vm = new AtomicReference<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            installFake(scenario, vm, true);
            openPrinter(scenario); awaitReady(vm.get());
            scenario.onActivity(a -> vm.get().diagnose(p, false));
            awaitReady(vm.get());
            await(() -> vm.get().message.getValue().startsWith("Transport reachable"));
            assertEquals(1, opens.get()); assertEquals(0, sends.get());
            // A real confirmation dialog is exercised, but cancelled; nothing is transmitted.
            onView(withText("Print Test Docket")).perform(scrollTo(), click());
            onView(withText("Cancel")).perform(click());
            assertEquals(1, opens.get()); assertEquals(0, sends.get());
            // This explicit test call only reaches the injected fake, never Android transports.
            scenario.onActivity(a -> vm.get().diagnose(p, true));
            awaitReady(vm.get());
            await(() -> vm.get().message.getValue().startsWith("Sent to printer"));
            assertEquals(2, opens.get()); assertEquals(1, sends.get());
            scenario.recreate();
            onView(withId(R.id.printerMessage)).check(matches(withText(
                    org.hamcrest.Matchers.startsWith("Sent to printer"))));
            assertTrue(new PrinterConfigurationRepository(storageContext).load().get(0)
                    .lastDiagnostic.startsWith("Sent to printer"));
            assertEquals(2, opens.get()); assertEquals(1, sends.get());
        }
    }

    @Test public void missingAuthorizationCannotSaveOrOpenTransport() {
        AtomicReference<PrinterManagementViewModel> vm = new AtomicReference<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            installFake(scenario, vm, false);
            openPrinter(scenario); awaitReady(vm.get());
            PrinterProfile p = new PrinterProfile(); p.name = "Locked"; p.endpoint = "192.0.2.10";
            scenario.onActivity(a -> {
                vm.get().save(p, false); vm.get().save(p, true);
                vm.get().diagnose(p, false); vm.get().diagnose(p, true);
                for (String type : Arrays.asList("LAN", "CLASSIC", "BLE")) {
                    vm.get().discovery(type).start(device -> fail("Denied discovery result"),
                            status -> assertTrue(status.contains("ADMIN")));
                }
            });
            assertTrue(new PrinterConfigurationRepository(storageContext).load().isEmpty());
            assertEquals(0, opens.get()); assertEquals(0, sends.get());
            onView(withId(R.id.addPrinter)).check(matches(org.hamcrest.Matchers.not(isEnabled())));
        }
    }

    @Test public void printerScreenRequiresBackendAdminSession() {
        dev.techlabs.staffplatform.auth.TestStaffApplication app =
                (dev.techlabs.staffplatform.auth.TestStaffApplication) InstrumentationRegistry
                        .getInstrumentation().getTargetContext().getApplicationContext();
        app.reset(false);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            await(() -> !app.sessions().state().busy);
            scenario.onActivity(a -> {
                new ViewModelProvider(a).get(MainViewModel.class).selectNavigation("settings.printer");
                a.getSupportFragmentManager().executePendingTransactions();
                assertNull(a.getSupportFragmentManager().findFragmentById(R.id.mainContent));
            });
            onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
            scenario.recreate();
            onView(withId(R.id.loginScreen)).check(matches(isDisplayed()));
        } finally { app.reset(true); }
    }

    @Test public void sessionRevocationClearsDraftAndRejectsFurtherOperations() {
        TestPrinterAuthorization authorization = new TestPrinterAuthorization(true);
        AtomicReference<PrinterManagementViewModel> vm = new AtomicReference<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            installFake(scenario, vm, authorization);
            openPrinter(scenario); awaitReady(vm.get());
            onView(withId(R.id.addPrinter)).perform(scrollTo(), click());
            onView(withId(R.id.printerName)).perform(scrollTo(), replaceText("Unsaved"));
            authorization.revoke();
            await(() -> !vm.get().editing && vm.get().draft == null);
            onView(withId(R.id.addPrinter)).check(matches(org.hamcrest.Matchers.not(isEnabled())));
            PrinterProfile p = new PrinterProfile(); p.name = "Denied"; p.endpoint = "192.0.2.1";
            scenario.onActivity(a -> { vm.get().save(p, false); vm.get().diagnose(p, true); });
            assertTrue(new PrinterConfigurationRepository(storageContext).load().isEmpty());
            assertEquals(0, opens.get()); assertEquals(0, sends.get());
        }
    }

    private void installFake(ActivityScenario<MainActivity> scenario,
            AtomicReference<PrinterManagementViewModel> reference, boolean authorized) {
        installFake(scenario, reference, new TestPrinterAuthorization(authorized));
    }

    private void installFake(ActivityScenario<MainActivity> scenario,
            AtomicReference<PrinterManagementViewModel> reference, TestPrinterAuthorization authorization) {
        scenario.onActivity(a -> {
            ViewModelProvider.Factory factory = new ViewModelProvider.Factory() {
                @Override public <T extends ViewModel> T create(Class<T> type) {
                    PrinterConnectionManager fake = p -> {
                        opens.incrementAndGet();
                        return new PrinterConnection() {
                            public void send(byte[] bytes) {
                                assertTrue(bytes.length > 0); sends.incrementAndGet();
                            }
                            public void close() {}
                        };
                    };
                    return type.cast(TestPrinterViewModels.create(a.getApplication(), storageContext, fake,
                            authorization));
                }
            };
            reference.set(new ViewModelProvider(a, factory).get(PrinterManagementViewModel.class));
        });
    }

    private void openPrinter(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> new ViewModelProvider(a).get(MainViewModel.class).selectNavigation("settings.printer"));
        checkPrinter(scenario);
    }
    private void checkPrinter(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> {
            a.getSupportFragmentManager().executePendingTransactions();
            assertTrue(a.getSupportFragmentManager().findFragmentById(R.id.mainContent) instanceof PrinterFragment);
            assertEquals("settings.printer", new ViewModelProvider(a).get(MainViewModel.class).getSelectedNavigation().getValue());
        });
        onView(withId(R.id.printerScroll)).check(matches(isDisplayed()));
    }
    private static void awaitReady(PrinterManagementViewModel vm) {
        await(() -> Boolean.FALSE.equals(vm.busy.getValue()));
    }
    private static void await(BooleanSupplier condition) {
        AtomicBoolean ready = new AtomicBoolean();
        long deadline = android.os.SystemClock.uptimeMillis() + 10000;
        do {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> ready.set(condition.getAsBoolean()));
            if (ready.get()) return;
            android.os.SystemClock.sleep(30);
        } while (android.os.SystemClock.uptimeMillis() < deadline);
        fail("Timed out waiting for application state");
    }
    private static void rotate(ActivityScenario<MainActivity> scenario, int orientation) throws Exception {
        AtomicInteger target = new AtomicInteger(-1);
        scenario.onActivity(a -> {
            if (a.getResources().getConfiguration().orientation != orientation)
                target.set((a.getWindow().getDecorView().getDisplay().getRotation() + 1) % 4);
        });
        if (target.get() >= 0) shell("wm user-rotation lock " + target.get());
        await(() -> {
            for (android.app.Activity a : androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
                    .getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)) {
                if (a instanceof MainActivity && a.hasWindowFocus()
                        && a.getResources().getConfiguration().orientation == orientation) return true;
            }
            return false;
        });
        // Orientation/focus can change before WindowManager finishes moving the window.
        // Match the existing sidebar tests: wait for that transition before touch injection.
        InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(500, 5000);
    }
    private static String shell(String command) throws IOException {
        ParcelFileDescriptor result = InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);
        try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(result);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024]; int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toString("UTF-8");
        }
    }
}
