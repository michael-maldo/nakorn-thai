package dev.techlabs.staffplatform;

import android.util.Log;
import android.os.Bundle;

import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;


import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import java.util.List;
import java.util.Collections;
import java.util.Set;
import dev.techlabs.staffplatform.navigation.NavigationItem;

import android.widget.Button;
import android.widget.TextView;

import android.graphics.Color;

import androidx.fragment.app.Fragment;
import dev.techlabs.staffplatform.features.dashboard.DashboardFragment;
import dev.techlabs.staffplatform.ordering.ui.OrdersFragment;
import dev.techlabs.staffplatform.features.settings.SettingsFragment;
import dev.techlabs.staffplatform.features.printer.PrinterFragment;

import dev.techlabs.staffplatform.navigation.NavigationProvider;
import dev.techlabs.staffplatform.navigation.SidebarRenderer;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    private dev.techlabs.staffplatform.identity.ui.AuthViewModel auth;
    private dev.techlabs.staffplatform.ordering.ui.OrdersViewModel orders;
    private android.media.ToneGenerator orderTone;

    public void navigateMenuManagement(String destination) {
        if (!auth.sessions().isAdmin()
                || !java.util.Set.of("settings.restaurantMenu", "settings.comboMeals").contains(destination)) return;
        MainViewModel navigation = new ViewModelProvider(this).get(MainViewModel.class);
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.mainContent);
        if (current instanceof dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard
                && ((dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard) current).confirmNavigation(destination)) return;
        navigation.selectNavigation(destination);
    }

    public void navigateToOrders() {
        if (!auth.sessions().isAdmin()) return;
        MainViewModel navigation = new ViewModelProvider(this).get(MainViewModel.class);
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.mainContent);
        if (!"orders".equals(navigation.getSelectedNavigation().getValue())
                && current instanceof dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard
                && ((dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard) current)
                    .confirmNavigation("orders")) return;
        navigation.selectNavigation("orders");
    }
    public androidx.lifecycle.ViewModelProvider.Factory ordersFactory() {
        return new androidx.lifecycle.ViewModelProvider.Factory() {
            @Override public <T extends androidx.lifecycle.ViewModel> T create(Class<T> type) {
                return type.cast(new dev.techlabs.staffplatform.ordering.ui.OrdersViewModel(
                    ((StaffPlatformApplication)getApplication()).ordersGraph()));
            }
        };
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.d(TAG, "LIFECYCLE: onCreate() - start");

        Log.d(TAG, "LIFECYCLE: onCreate() Activity=" + System.identityHashCode(this));

        // configure the window and create shell
        WindowCompat.enableEdgeToEdge(getWindow());
        // inflates XML: it constructs Java View objects from the layout description
        // and installs them as the Activity’s content.
        // Their final measurement and drawing happen through subsequent framework work.

        // R.layout and R.id are generated resource identifiers.
        // They connect compiled Java code to XML resources and View IDs.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_auth_host);
        auth = new ViewModelProvider(this).get(dev.techlabs.staffplatform.identity.ui.AuthViewModel.class);
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(
                new androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
                    @Override public void onFragmentPreAttached(
                            androidx.fragment.app.FragmentManager manager, Fragment fragment,
                            android.content.Context context) {
                        // Protect the transition before a new screen or dialog creates its views.
                        setSecureWindow(getWindow(), true);
                    }
                    @Override public void onFragmentStarted(
                            androidx.fragment.app.FragmentManager manager, Fragment fragment) {
                        updateScreenshotProtection();
                    }
                    @Override public void onFragmentResumed(
                            androidx.fragment.app.FragmentManager manager, Fragment fragment) {
                        updateScreenshotProtection();
                    }
                }, true);


        // For this fresh launch, the provider creates a MainViewModel.
        // Its field initializers establish the initial state
        // before its constructor body executes
        // Sidebar expanded means labels are visible and the sidebar is wide.
        // Expanded menus empty means Orders and Settings have not opened their children.
        // These are independent states.
        ViewModelProvider vmp = new ViewModelProvider(this);
        MainViewModel viewModel = vmp.get(MainViewModel.class);
        orders = new ViewModelProvider(this, ordersFactory())
                .get(dev.techlabs.staffplatform.ordering.ui.OrdersViewModel.class);
        findViewById(R.id.orderAlerts).setOnClickListener(v -> {
            if (auth.sessions().isAdmin()
                    && getSupportFragmentManager().findFragmentByTag("orderAlerts") == null)
                new dev.techlabs.staffplatform.ordering.ui.OrderAlertsDialog()
                        .show(getSupportFragmentManager(), "orderAlerts");
        });
        findViewById(R.id.orderAcknowledge).setOnClickListener(v -> orders.acknowledge());
        orders.state.observe(this, state -> {
            boolean allowed = auth.sessions().isAdmin();
            TextView connection = findViewById(R.id.orderConnection);
            connection.setText((state.error != null ? "Monitoring unavailable — stale data"
                    : state.loading ? "Synchronizing orders…"
                    : state.lastSync == 0 ? "Waiting for first synchronization" : "Foreground monitoring")
                    + " · " + state.column("NEW").size() + " pending"
                    + (state.lastSync == 0 ? "" : " · Last sync "
                    + dev.techlabs.staffplatform.ordering.ui.OrderPresentation.time(
                        java.time.Instant.ofEpochMilli(state.lastSync).toString()) + " (Melbourne)"));
            ((TextView) findViewById(R.id.orderAlertText))
                    .setText(getString(R.string.ord_dashboard_alert_body, state.unacknowledged));
            findViewById(R.id.orderAlertBar).setVisibility(
                    allowed && state.unacknowledged > 0 ? View.VISIBLE : View.GONE);
            Button alerts = findViewById(R.id.orderAlerts);
            alerts.setText(state.unacknowledged > 0
                    ? getString(R.string.ord_dashboard_alert_title) + " " + state.unacknowledged
                    : getString(R.string.ord_dashboard_alert_title));
            alerts.setEnabled(allowed);
            dev.techlabs.staffplatform.ordering.data.OrdersGraph graph =
                    ((StaffPlatformApplication) getApplication()).ordersGraph();
            if (state.alertSequence > graph.heardAlertSequence) {
                graph.heardAlertSequence = state.alertSequence;
                if (allowed && state.foreground) {
                    try {
                        if (orderTone == null) orderTone = new android.media.ToneGenerator(
                                android.media.AudioManager.STREAM_NOTIFICATION, 80);
                        orderTone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 600);
                    } catch (RuntimeException unavailable) {
                        // The visible alert remains available if audio cannot be played.
                    }
                }
            }
        });

        // The Activity builds the navigation definitions
        // It returns this object tree
        // Dashboard
        //         Orders
        //         ├── Pending
        //         ├── Preparing
        //         └── Completed
        //         Settings
        //         ├── General
        //         └── Printing
        // These are data objects, not Android Views or Fragments.
        // Each NavigationItem constructor, line 28 stores its ID, title, icon, and children.
        // It copies the child list and exposes it as unmodifiable.
        // The provider describes what navigation exists.
        List<NavigationItem> navigationItems = NavigationProvider.getSidebarItems();

        // The renderer decides how it appears.
        LinearLayout navigationContainer = findViewById(R.id.navigationContainer);

        // Creates the navigation callback object
        SidebarRenderer.OnNavigationClick navigationClick =
                new SidebarRenderer.OnNavigationClick() {

                    @Override
                    public void onNavigate(String navigationId) {
                        Fragment current = getSupportFragmentManager().findFragmentById(R.id.mainContent);
                        if (!navigationId.equals(viewModel.getSelectedNavigation().getValue())
                                && current instanceof dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard
                                && ((dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard) current)
                                    .confirmNavigation(navigationId)) return;
                        viewModel.selectNavigation(navigationId);
                    }

                    @Override
                    public void onToggleMenu(String menuId) {
                        viewModel.toggleMenu(menuId);
                    }
                };
        // This creates a reusable action
        // that rebuilds the sidebar using the ViewModel’s current state
        // Runnable is a Java interface with a run() method.
        // The lambda supplies that method’s implementation.
        // Declaring it stores the action.
        // Its body executes whenever your code calls
        // renderSidebar.run();
        // Calling run() executes synchronously on the current thread
        // —it does not start a background thread.
        Runnable renderSidebar = () -> {
            if (!auth.sessions().isAdmin()) { navigationContainer.removeAllViews(); return; }

            // First, it reads whether the sidebar is expanded
            // getSidebarExpanded() returns the LiveData<Boolean> holder.
            // getValue() retrieves its current value.
            // -true: wide sidebar with labels.
            // -false: narrow sidebar with icons.
            Boolean expanded = viewModel.getSidebarExpanded().getValue();

            // Next, it reads which parent menus are open
            // For example:
            // ["orders", "settings"]
            // This means both parents’ children
            // should appear when the sidebar is expanded.
            // These menu IDs are separate from the sidebar’s width state.

            Set<String> expandedMenus = viewModel.getExpandedMenus().getValue();

            // Finally, it passes everything to the renderer
            SidebarRenderer.render(
                    this,
                    navigationContainer,
                    navigationItems,
                    expandedMenus == null
                            ? Collections.emptySet()
                            : expandedMenus,
                    viewModel.getSelectedNavigation().getValue(),
                    Boolean.TRUE.equals(expanded),
                    navigationClick
            );
        };

        // Registers three LiveData observers.
        // Creating a lambda stores executable behavior.
        // It does not immediately execute its body
        // During onCreate(),
        // the Activity has not yet reached LiveData’s active lifecycle state.
        // These registrations generally do not execute their observer bodies immediately.

        // Observed state: Expanded menus
        // Rerender sidebar
        viewModel.getExpandedMenus().observe(this, value -> {
            renderSidebar.run();
        });

        // Observed state: Selected destination
        // Rerender sidebar and choose fragment
        viewModel.getSelectedNavigation().observe(this, selectedId -> {

            if (!auth.sessions().isAdmin()) return;
            Log.d(TAG, "Selected navigation = " + selectedId);

            // Always update the sidebar first.
            renderSidebar.run();

            Fragment currentFragment = getSupportFragmentManager().findFragmentById(R.id.mainContent);

            Fragment destination;

            switch (selectedId) {

                case "dashboard":
                    if (currentFragment instanceof DashboardFragment) {
                        return;
                    }
                    destination = new DashboardFragment();
                    break;

                case "reservations":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.reservations.ReservationsFragment) return;
                    destination = new dev.techlabs.staffplatform.features.reservations.ReservationsFragment();
                    break;

                case "orders":
                    if (currentFragment instanceof OrdersFragment) {
                        return;
                    }
                    destination = new OrdersFragment();
                    break;

                case "settings.timekeeping": // Restore previously selected placeholder IDs.
                case "admin.timekeeping":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.timekeeping.TimekeepingFragment) return;
                    destination = new dev.techlabs.staffplatform.features.timekeeping.TimekeepingFragment();
                    break;

                case "settings.staff":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.staffadmin.StaffAdminFragment) return;
                    destination = new dev.techlabs.staffplatform.features.staffadmin.StaffAdminFragment();
                    break;

                case "settings.homePage":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.homepage.HomePageFragment) return;
                    destination = new dev.techlabs.staffplatform.features.homepage.HomePageFragment();
                    break;

                case "settings.businessSettings":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.businesssettings.BusinessSettingsFragment) return;
                    destination = new dev.techlabs.staffplatform.features.businesssettings.BusinessSettingsFragment();
                    break;

                case "settings.paypal":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.paypal.PayPalSettingsFragment) return;
                    destination = new dev.techlabs.staffplatform.features.paypal.PayPalSettingsFragment();
                    break;

                case "settings.comboMeals":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.restaurantmenu.combos.ComboMealsFragment) return;
                    destination = new dev.techlabs.staffplatform.features.restaurantmenu.combos.ComboMealsFragment();
                    break;

                case "settings.menu": // Retain compatibility with a previously selected placeholder ID.
                case "settings.restaurantMenu":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuFragment) return;
                    destination = new dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuFragment();
                    break;

                case "settings.googleReviews":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.googlereviews.GoogleReviewsFragment) return;
                    destination = new dev.techlabs.staffplatform.features.googlereviews.GoogleReviewsFragment();
                    break;

                case "settings.restaurants":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.restaurantscheduling.RestaurantSchedulingFragment) return;
                    destination = new dev.techlabs.staffplatform.features.restaurantscheduling.RestaurantSchedulingFragment();
                    break;

                case "settings.emailSmtp":
                    if (currentFragment instanceof dev.techlabs.staffplatform.features.smtpsettings.SmtpSettingsFragment) return;
                    destination = new dev.techlabs.staffplatform.features.smtpsettings.SmtpSettingsFragment();
                    break;

                case "settings.printer":
                    if (currentFragment instanceof PrinterFragment) {
                        return;
                    }
                    destination = new PrinterFragment();
                    break;

                case "settings":
                    if (currentFragment instanceof SettingsFragment) {
                        return;
                    }
                    destination = new SettingsFragment();
                    break;

                default:
                    // Submenu destinations are not implemented yet.
                    Log.d(TAG, "No Fragment mapped yet: " + selectedId);
                    return;
            }

            setSecureWindow(getWindow(), true);
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.mainContent, destination)
                    .commit();
        });


        // Observed state: Sidebar width state
        // Apply with and rerender sidebar
        LinearLayout sidebar = findViewById(R.id.sidebar);
        viewModel.getSidebarExpanded().observe(this, expanded -> {
            ViewGroup.LayoutParams params = sidebar.getLayoutParams();
            float density = getResources().getDisplayMetrics().density;
            params.width = (int) ((expanded ? 220 : 72) * density);
            sidebar.setLayoutParams(params);
            renderSidebar.run();
        });

        // The hamburger listener at line 269 is also registered now,
        // but no click occurs during launch
        ImageButton menuToggleButton = findViewById(R.id.menuToggleButton);
        menuToggleButton.setOnClickListener(v -> {
            Log.d(TAG, "Hamburger clicked");
            viewModel.toggleSidebar();
        });

        findViewById(R.id.logoutButton).setOnClickListener(v -> auth.logout());
        auth.state.observe(this, state -> {
            String key = auth.sessions().adminSessionKey();
            boolean allowed = key != null;
            if (!allowed) setSecureWindow(getWindow(), true);
            findViewById(R.id.staffShell).setVisibility(allowed ? View.VISIBLE : View.GONE);
            findViewById(R.id.loginContent).setVisibility(allowed ? View.GONE : View.VISIBLE);
            boolean changed = viewModel.bindSession(key);
            if (!allowed || changed) {
                for (Fragment dialog : getSupportFragmentManager().getFragments()) {
                    if (dialog instanceof androidx.fragment.app.DialogFragment
                            && dialog.getClass().getName().startsWith(
                                    "dev.techlabs.staffplatform.ordering.ui."))
                        ((androidx.fragment.app.DialogFragment) dialog).dismissAllowingStateLoss();
                }
            }
            if (!allowed) {
                navigationContainer.removeAllViews();
                Fragment protectedContent = getSupportFragmentManager().findFragmentById(R.id.mainContent);
                if (protectedContent != null) getSupportFragmentManager().beginTransaction()
                        .remove(protectedContent).commitNow();
            } else if (changed) {
                renderSidebar.run(); // bindSession already notified the destination observer.
            } else if (getSupportFragmentManager().findFragmentById(R.id.mainContent) == null) {
                renderSidebar.run();
                viewModel.selectNavigation(viewModel.getSelectedNavigation().getValue());
            }
            updateScreenshotProtection();
        });
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.authHost), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });


        Log.d(TAG, "LIFECYCLE: onCreate() - end");
    }

    /** Allow only known non-credential screens; login and future screens stay protected. */
    private void updateScreenshotProtection() {
        Fragment content = getSupportFragmentManager().findFragmentById(R.id.mainContent);
        boolean allow = auth != null && auth.sessions().isAdmin()
                && (content instanceof DashboardFragment
                || content instanceof SettingsFragment
                || content instanceof dev.techlabs.staffplatform.features.timekeeping.TimekeepingFragment
                || content instanceof dev.techlabs.staffplatform.features.reservations.ReservationsFragment
                || content instanceof dev.techlabs.staffplatform.features.homepage.HomePageFragment
                || content instanceof dev.techlabs.staffplatform.features.businesssettings.BusinessSettingsFragment
                || content instanceof dev.techlabs.staffplatform.features.googlereviews.GoogleReviewsFragment
                || content instanceof dev.techlabs.staffplatform.features.restaurantscheduling.RestaurantSchedulingFragment
                || content instanceof dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuFragment
                || content instanceof dev.techlabs.staffplatform.features.restaurantmenu.combos.ComboMealsFragment
                || content instanceof PrinterFragment);
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof androidx.fragment.app.DialogFragment && fragment.isVisible()
                    && fragment.getClass().getName().startsWith("dev.techlabs.staffplatform.ordering.ui."))
                allow = false;
        }
        setSecureWindow(getWindow(), !allow);
        updateDialogProtection(getSupportFragmentManager(), !allow);
    }

    private static void setSecureWindow(android.view.Window window, boolean secure) {
        if (secure) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
    }

    private static void updateDialogProtection(
            androidx.fragment.app.FragmentManager manager, boolean secure) {
        for (Fragment fragment : manager.getFragments()) {
            if (fragment instanceof androidx.fragment.app.DialogFragment) {
                android.app.Dialog dialog =
                        ((androidx.fragment.app.DialogFragment) fragment).getDialog();
                if (dialog != null && dialog.getWindow() != null)
                    setSecureWindow(dialog.getWindow(), secure);
            }
            if (fragment.isAdded()) updateDialogProtection(fragment.getChildFragmentManager(), secure);
        }
    }

    @Override
    protected void onStart() {
        // The Activity reaches the STARTED lifecycle state.
        // LiveData delivers its stored values to the active observers
        // —even though the user hasn’t clicked anything.
        super.onStart();
        auth.sessions().foreground(true);
        ((StaffPlatformApplication) getApplication()).ordersGraph().monitor.setForeground(true);
        Log.d(TAG, "LIFECYCLE: onStart()");
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateScreenshotProtection();
        Log.d(TAG, "LIFECYCLE: onResume()");
    }

    @Override
    protected void onPause() {
        super.onPause();
        Log.d(TAG, "LIFECYCLE: onPause()");
    }

    @Override
    protected void onStop() {
        ((StaffPlatformApplication) getApplication()).ordersGraph().monitor.setForeground(false);
        auth.sessions().foreground(false);
        super.onStop();
        Log.d(TAG, "LIFECYCLE: onStop()");
    }

    @Override
    protected void onDestroy() {
        if (orderTone != null) orderTone.release();
        super.onDestroy();
        Log.d(TAG, "LIFECYCLE: onDestroy()");
    }
}
