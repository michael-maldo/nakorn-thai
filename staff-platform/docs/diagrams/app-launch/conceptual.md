# StaffPlatform launch: conceptual sequence

## What happens when I tap the StaffPlatform app icon?

Android resolves the launcher intent to `dev.techlabs.staffplatform.MainActivity`, creates that Activity, and calls its lifecycle methods. `MainActivity.onCreate()` inflates the staff shell, creates or retrieves `MainViewModel`, prepares navigation, and registers lifecycle-bound observers. When the Activity becomes `STARTED`, LiveData delivers the pre-seeded navigation and sidebar state. That state selects Dashboard and queues a Fragment replacement; FragmentManager later creates and attaches the dashboard view. Android then resumes the Activity, leaving the Dashboard screen and navigation controls available for interaction.

## Level 1 sequence diagram

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant Android as Android Framework
    participant Activity as MainActivity
    participant VM as MainViewModel
    participant FM as FragmentManager
    participant Dashboard as DashboardFragment

    User->>Android: Tap StaffPlatform icon
    Android->>Activity: Instantiate and call onCreate(savedInstanceState)
    activate Activity
    Activity->>Activity: Inflate activity_staff_shell
    Activity->>VM: Obtain ViewModel and register observers
    Note over VM: Initial state: Dashboard selected,<br/>sidebar expanded, no expanded menus
    Android->>Activity: onStart()
    Activity->>VM: LiveData delivers current state
    Activity->>FM: Queue replace(mainContent, DashboardFragment)
    Note over FM,Dashboard: commit() queues the transaction,<br/>FragmentManager executes it later
    FM->>Dashboard: Create fragment view
    Android->>Activity: onResume()
    Activity-->>User: Dashboard shell is visible and interactive
    deactivate Activity
```

## Walkthrough

1. The tap launches the manifest component marked with `MAIN` and `LAUNCHER`: `.MainActivity`.
2. Android creates `MainActivity` and calls `onCreate()`. App code calls `super.onCreate()` and inflates `activity_staff_shell`; this provides the top bar, navigation container, and empty FragmentContainerView.
3. `ViewModelProvider(this).get(MainViewModel.class)` obtains the Activity-scoped ViewModel. On a fresh Activity store, the ViewModel constructor creates the initial values: `dashboard`, expanded sidebar, and an empty expanded-menu set.
4. The Activity prepares the sidebar item model and observers during `onCreate()`. The observer calls are registrations, not immediate callbacks. `MainActivity` is not yet `STARTED`.
5. When Android advances the Activity to `STARTED`, the owner-bound observers become active and LiveData delivers their current values. The selected ID `dashboard` drives the initial destination.
6. The selected observer calls `beginTransaction().replace(...).commit()`. `commit()` enqueues the operation. FragmentManager later performs it, creates `DashboardFragment`'s view, and inserts it into `mainContent`.
7. Android calls `onResume()`. The first screen is the expanded staff shell with Dashboard selected, Dashboard content shown, and Dashboard/Orders/Settings navigation rows. It can receive user input once resumed and drawn; exact first-frame timing is not determined by these Java callbacks alone.

## Learning points

- **Launcher Activity:** The manifest's `MAIN` action plus `LAUNCHER` category makes `.MainActivity` the icon launch target. No custom `Application` class is declared.
- **Creation and lifecycle:** Android invokes `onCreate()`, then later invokes `onStart()` and `onResume()`. The Activity itself does not call these callbacks.
- **Constructor versus `onCreate()`:** Android/framework machinery constructs the Activity before `onCreate()`. The Activity has no explicit constructor here. `MainViewModel()` is a separate constructor invoked by the ViewModel provider when it needs a new instance.
- **Layout inflation:** `setContentView(R.layout.activity_staff_shell)` inflates the XML hierarchy. `activity_main.xml` is present but is not the active layout in `onCreate()`.
- **ViewModel retention:** The Activity-scoped provider returns the existing ViewModel across configuration recreation when the same ViewModelStore is retained; a new process or fresh store creates a new ViewModel. The code does not persist these values across process death.
- **LiveData timing:** `observe(this, ...)` registers observers with the Activity as lifecycle owner. Because the LiveData fields have initial values, each active observer receives its current value when active. Registration occurs in `onCreate()`; activation happens as lifecycle reaches `STARTED`.
- **Fragment creation versus display:** `new DashboardFragment()` constructs a Java object. `commit()` queues the replacement. FragmentManager later attaches it and calls `onCreateView()`, which inflates `fragment_dashboard.xml`.
- **Initialization versus interaction:** The content and listeners are set up in `onCreate()`. `onResume()` means the Activity has reached its resumed lifecycle state; drawing the first frame may occur on a later traversal, so “fully displayed” cannot be timed precisely from these source methods alone.

## Source references

| Evidence | Source |
|---|---|
| Launcher declaration | [`app/src/main/AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml#L14-L23), `<activity android:name=".MainActivity">` with `MAIN` / `LAUNCHER` filter |
| Active content layout, ViewModel lookup, nav provider and observer setup | [`MainActivity.java`](../../../app/src/main/java/dev/techlabs/staffplatform/MainActivity.java#L41-L115) |
| Selected navigation observer and queued fragment replacement | [`MainActivity.java`](../../../app/src/main/java/dev/techlabs/staffplatform/MainActivity.java#L139-L185) |
| Sidebar sizing, insets and lifecycle callbacks | [`MainActivity.java`](../../../app/src/main/java/dev/techlabs/staffplatform/MainActivity.java#L267-L346) |
| Initial LiveData values and constructor | [`MainViewModel.java`](../../../app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java#L12-L24) |
| Navigation model | [`NavigationProvider.java`](../../../app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationProvider.java#L9-L62) |
| Shell and fragment container | [`activity_staff_shell.xml`](../../../app/src/main/res/layout/activity_staff_shell.xml) |
| Sidebar row inflation/rendering | [`SidebarRenderer.java`](../../../app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java#L28-L59), [`item_sidebar.xml`](../../../app/src/main/res/layout/item_sidebar.xml) |
| Dashboard view inflation | [`DashboardFragment.java`](../../../app/src/main/java/dev/techlabs/staffplatform/features/dashboard/DashboardFragment.java#L15-L37), [`fragment_dashboard.xml`](../../../app/src/main/res/layout/fragment_dashboard.xml) |

## Ordering caveat

The app source proves the observer registration order and the `commit()` call, but it does not include AndroidX Lifecycle/FragmentManager internals or the main-loop scheduling details. In particular, it cannot establish the exact interleaving of observer callbacks, fragment attachment/view creation, the Activity's `onStart()` log after `super.onStart()`, and `onResume()`. Confirm on a device with the existing `MainActivity`, `MainViewModel`, and `DashboardFragment` Logcat tags; add timestamped logs around observer bodies and immediately before/after `commit()` if exact ordering is needed. To distinguish view creation from first draw, use `onDraw`/frame tracing or Android Studio system tracing rather than relying only on lifecycle logs.
