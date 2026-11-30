# Journey 6: Activity recreation and ViewModel state retention

Inspected on 5 November 2026. Line links refer to the current implementation and may move after later edits.

Previous journey: [Collapsed sidebar flyout interaction](code-tracing-collapsed-flyout.md).

This journey follows a normal configuration change, such as rotation, while the app's process remains alive. It also distinguishes that scenario from process death and a genuinely fresh launch.

## 1. Prepare a recognizable state

From a fresh launch:

1. Expand Orders.
2. Select Pending.
3. Collapse the sidebar.

The expected state is:

| Value or component | Before rotation |
|---|---|
| sidebarExpanded | false |
| expandedMenus | Contains orders |
| selectedNavigation | orders.pending |
| Visible sidebar | Top-level icons, Orders highlighted |
| Main Fragment | DashboardFragment, assuming the fresh-launch path |

The main Fragment remains Dashboard because orders.pending is not a mapped Fragment route. State retention does not add the missing mapping.

Use these distinct values to tell retained state apart from defaults. Merely rotating with Dashboard selected and all menus closed is a weak demonstration because recreated defaults could look identical.

## 2. Android decides to recreate the Activity

**Entry point: framework configuration handling.**

The manifest's MainActivity declaration at [AndroidManifest.xml:14](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/AndroidManifest.xml:14) does not declare configChanges for orientation or a fixed screen orientation.

When a rotation produces the normal Activity recreation, Android tears down the old Activity and creates a replacement for the new configuration. Not every window resize must recreate the Activity, so verify that onCreate() actually runs in the experiment.

There is no application method named rotate() in this path. Android initiates the lifecycle transition.

The old and new Activity instances normally live in the same process during this configuration change.

## 3. The old Activity moves down its lifecycle

The custom lifecycle overrides are:

| Callback | Executable source location |
|---|---|
| onPause() | [MainActivity.java:351](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:351) |
| onStop() | [MainActivity.java:357](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:357) |
| onDestroy() | [MainActivity.java:363](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:363) |

They delegate to the superclass and log. They do not manually save selectedNavigation or expandedMenus.

A simplified normal recreation path is:

```text
Old Activity:
  onPause()
  onStop()
  onDestroy()

New Activity:
  onCreate(savedInstanceState)
  onStart()
  onResume()
```

Saved-state callbacks and Fragment lifecycle callbacks also participate; this diagram is not a promise about every callback's detailed interleaving.

At the old Activity's destruction breakpoint, inspect isChangingConfigurations(). For the configuration-recreation case it should be true. isFinishing() should normally be false.

An onDestroy() callback alone does not tell you whether navigation state is supposed to survive: Android also destroys Activities when they finish.

## 4. AndroidX retains the Activity's ViewModelStore

The original ViewModel came from [MainActivity.java:66](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:66):

```java
new ViewModelProvider(this).get(MainViewModel.class)
```

The Activity is the ViewModelStoreOwner. AndroidX retains its ViewModelStore through configuration recreation and supplies it to the replacement Activity.

The same MainViewModel object therefore remains available, including its three existing MutableLiveData instances and their current values:

- sidebarExpanded at [MainViewModel.java:17](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:17).
- selectedNavigation at [MainViewModel.java:18](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:18).
- expandedMenus at [MainViewModel.java:19](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:19).

These are ordinary Java object fields kept in memory. They are not serialized into savedInstanceState by this class.

The constructor at [MainViewModel.java:21](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:21) does not run again for the retained instance. Its field initializers do not rerun either. A field initializer is part of constructing an object, not part of retrieving an existing one from a provider.

When an Activity really finishes and its store is cleared, ViewModel.onCleared() is called. MainViewModel does not override that callback. Configuration recreation does not clear its store in this way.

The surviving ViewModel contains state values, not references to the Activity, sidebar Views, or PopupWindow.

## 5. The old Views and transient popup are discarded

The old Activity's View hierarchy belongs to that Activity instance. It is not preserved as the new Activity's hierarchy.

If a flyout is open, its anchor's attach-state listener at [navigation/SidebarRenderer.java:167](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:167) participates in cleanup. When the old row detaches, onViewDetachedFromWindow() at line 169 dismisses the popup. The dismissal listener at line 172 removes the attachment listener.

FlyoutNavigation's stack is a temporary object captured by the popup callbacks. It is not stored in the retained ViewModel or saved state. A later popup opening starts a new stack at its root.

Distinguish these two outcomes:

| State | Across normal rotation |
|---|---|
| Selected leaf ID | Retained by MainViewModel |
| Remembered expanded-menu IDs | Retained by MainViewModel |
| Whether sidebar is wide or collapsed | Retained by MainViewModel |
| Open popup and drill-down path | Closed/discarded |
| Popup scroll position | Not explicitly restored |

The framework also cleans up Activity windows. Exact cleanup timing need not be used as the mechanism for restoring navigation state.

## 6. Android calls onCreate() on a new Activity

**Framework lifecycle callback:** [MainActivity.java:42](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:42).

The new Activity receives savedInstanceState, normally non-null for this recreation. The call to super.onCreate(savedInstanceState) at line 43 allows AndroidX and framework restoration to run.

That Bundle and the retained ViewModelStore are different mechanisms:

- The Bundle carries saved state used by framework components.
- The retained store supplies the same ViewModel object during a configuration change.

MainActivity has no custom onSaveInstanceState() override, and it does not manually read its navigation values from the Bundle.

At [MainActivity.java:46](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:46), the existing log prints System.identityHashCode(this). The new Activity should have a different identity from the old one.

At [MainActivity.java:51](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:51), setContentView() inflates a new shell hierarchy. The sidebar again begins with the XML width of 220dp from [activity_staff_shell.xml:46](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/activity_staff_shell.xml:46), but the observer will apply the retained width state before normal interaction resumes.

At line 66, ViewModelProvider obtains the retained MainViewModel.

At [MainActivity.java:74](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:74), NavigationProvider.getSidebarItems() creates a new navigation definition tree. That tree is not itself retained by MainViewModel. The state is associated with stable IDs, so newly created NavigationItem objects can still match the retained selected and expanded IDs.

## 7. New callbacks and observers bind the new Views

onCreate() repeats its wiring:

- New navigation container reference at line 76.
- New navigation callback object at line 79.
- New renderSidebar Runnable at line 93.
- New LiveData observer registrations at lines 113, 139, and 277.
- New hamburger click listener at line 269.
- New window-insets listener at line 330.

These callbacks reference the new Activity and its new Views.

LiveData removes lifecycle-bound observers when their owner reaches DESTROYED. The old Activity's observers do not remain as permanent subscribers to the retained ViewModel.

During onCreate(), the new owner has not yet reached LiveData's active state, so registration is different from delivery.

## 8. Lifecycle activation replays the retained values

**Framework lifecycle transition, then LiveData notifications.**

When the new Activity reaches STARTED, each new observer becomes active and receives the latest stored value.

There is no new toggleMenu(), selectNavigation(), or toggleSidebar() call required for this.

For the prepared example:

| Observer | Value delivered | UI work |
|---|---|---|
| Expanded-menu observer at line 113 | Set containing orders | Rerender sidebar |
| Selected-navigation observer at line 139 | orders.pending | Rerender highlighting, then check route |
| Sidebar observer at line 277 | false | Set width to 72dp-equivalent pixels and rerender |

The renderer reads all three current values on each run. There may be several sidebar rebuilds during initialization; do not rely on a particular breakpoint order among observers to reason about final state.

Each observer's Java body runs synchronously when LiveData dispatches it on the main thread. Initial delivery here is triggered by lifecycle activation, rather than by a button's setValue() call.

The sidebar observer recomputes width using the current resources' density at [MainActivity.java:281](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:281) and applies it at line 285. Android later measures and draws the new hierarchy.

For collapsed rendering, expandedMenus still contains orders, but child rows are omitted because sidebarExpanded is false. Expanding the sidebar later reveals those remembered children.

Window insets are delivered again to the new root; the callback at [MainActivity.java:331](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:331) applies padding for the new window configuration.

## 9. Fragment restoration uses FragmentManager

The retained ViewModel does not retain the Fragment object.

These Fragment classes use normal AndroidX Fragment behavior; they do not opt into retaining the Fragment instance. FragmentManager normally recreates the component and its View hierarchy from its saved state during Activity recreation.

The public empty constructor and onCreateView() implementation can be inspected at [DashboardFragment.java:19](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/dashboard/DashboardFragment.java:19) and [DashboardFragment.java:25](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/dashboard/DashboardFragment.java:25). The other two Fragment classes follow the same pattern.

The restored Fragment is associated with the same mainContent container ID declared at [activity_staff_shell.xml:63](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/activity_staff_shell.xml:63).

When the selected observer runs, it calls findFragmentById() at [MainActivity.java:148](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:148):

- For a mapped selected ID and a restored Fragment of the expected class, the class guard returns without scheduling another replacement.
- For orders.pending, the default branch at line 175 returns without replacing anything. The restored Dashboard Fragment remains the displayed content in the prepared example.

A callback such as DashboardFragment.onCreateView() can therefore run after rotation even when the Activity's new DashboardFragment() expression is not executed. FragmentManager, rather than the selection switch, may be the creator during restoration.

Detailed timing of Fragment restoration spans framework work around Activity creation and startup. Inspect the actual currentFragment at the observer rather than assuming every restoration step occurred entirely inside one visible application line.

## Retained state versus reconstructed UI

```mermaid
flowchart TD
    Old["Old Activity and Views"] -->|configuration change| Destroy["Old Activity destroyed"]
    VM["MainViewModel: same instance and values"] --> Store["Retained ViewModelStore"]
    Destroy --> New["New Activity: onCreate"]
    Store -->|ViewModelProvider.get| New
    New --> Layout["Inflate new shell and register observers"]
    Layout --> Active["Lifecycle reaches STARTED"]
    Active --> Replay["LiveData delivers latest values"]
    Replay --> UI["Apply width, rows, and selection highlighting"]
    Saved["FragmentManager saved state"] --> Restored["Recreated Fragment and content View"]
    Restored --> UI
```

The persistence mechanism is the in-memory ViewModelStore. The visible result comes from rendering those retained values into newly created Views.

## 10. Limits: process death and a new launch

MainViewModel uses plain LiveData field initializers. It has no SavedStateHandle, database, preferences, or other explicit persistence for these navigation values.

| Situation | Current navigation-state behavior |
|---|---|
| Normal configuration recreation in the same process | Same ViewModel and values |
| Stop and return while Activity still exists | Existing state; active observers receive latest values as needed |
| Activity finishes, then a new Activity is launched | New ViewModel with defaults |
| Process is killed and app is later restored | Old Java objects no longer exist; new ViewModel with defaults |

FragmentManager or the framework may restore saved Fragment/View state after process death. That does not imply the old MainViewModel survived.

Because a new ViewModel defaults selectedNavigation to dashboard, its observer may replace a restored non-Dashboard Fragment with Dashboard. The current code does not coordinate navigation-state persistence with process restoration.

Android may kill a background process without calling the Activity's onDestroy() or the ViewModel's onCleared(). Do not treat those callbacks as guaranteed durable-save opportunities.

The developer option "Don't keep activities" is not a reliable substitute for a same-instance ViewModel rotation experiment: it deliberately destroys stopped Activities and may clear their stores.

## Exact debugger route

Use a fresh Debug launch first, then prepare the distinct state listed above. Keep the screen awake and enable rotation. Use Resume between lifecycle callbacks.

| Breakpoint | Inspect |
|---|---|
| [MainViewModel.java:23](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:23) | Hits on initial construction; should not hit again solely for normal rotation |
| [MainActivity.java:74](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:74) | Provider call at line 66 has completed: inspect viewModel's identity and its three values |
| [MainActivity.java:351](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:351) | Old Activity's onPause(); inspect this identity |
| [MainActivity.java:357](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:357) | onStop(); compare lifecycle progression |
| [MainActivity.java:363](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:363) | Old Activity: isChangingConfigurations(), isFinishing() |
| [MainActivity.java:43](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:43) | New onCreate(): savedInstanceState and this identity |
| [MainActivity.java:46](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:46) | New Activity log and identity; superclass restoration has been entered |
| [MainActivity.java:76](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:76) | New navigationItems tree; inspect its object identities |
| [MainActivity.java:114](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:114) | Retained expanded-menu set delivered to the new observer |
| [MainActivity.java:141](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:141) | Retained selectedId delivered |
| [MainActivity.java:152](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:152) | currentFragment's class and selectedId; inspect restored content |
| [MainActivity.java:279](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:279) | Observer expanded=false, new sidebar View reference |
| [MainActivity.java:283](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:283) | New density, requested width computation |
| [navigation/SidebarRenderer.java:84](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:84) | Collapsed Orders row's highlighted and ancestor values |
| [navigation/SidebarRenderer.java:169](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:169) | If a popup was open, observe old-anchor detach and dismissal |
| [DashboardFragment.java:30](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/dashboard/DashboardFragment.java:30) | New content View creation; inspect call stack for FragmentManager restoration |

At MainActivity line 74, the local viewModel is available after the provider call. Record its debugger object identity before and after rotation.

Useful read-only expressions in the appropriate frame:

```java
System.identityHashCode(this) // Activity frame
System.identityHashCode(viewModel) // After provider.get(), in onCreate()
viewModel.getSidebarExpanded().getValue()
viewModel.getExpandedMenus().getValue()
viewModel.getSelectedNavigation().getValue()
isChangingConfigurations()
isFinishing()
getLifecycle().getCurrentState()
getSupportFragmentManager().findFragmentById(R.id.mainContent)
```

Expected comparison:

```text
Activity identity:      changes
ViewModel identity:     remains the same
Navigation tree:        new objects
Sidebar row Views:      new objects
Three navigation values: retained
```

A breakpoint stops before its line executes. At line 66 itself, the local viewModel assignment has not happened yet. Use line 74 to inspect the completed lookup.

Do not invoke state-mutating methods through Evaluate Expression merely to inspect state.

## Exercises and existing automated coverage

### Exercise A: rotation with recognizable state

1. Select Pending with Orders expanded.
2. Collapse the sidebar and record all three ViewModel values and its identity.
3. Rotate the tablet.
4. Follow old-Activity teardown and new-Activity creation.
5. Confirm a different Activity identity, the same ViewModel identity, and no new ViewModel constructor log.
6. Confirm Orders' collapsed icon remains highlighted.
7. Expand the sidebar and confirm Orders' children and Pending's exact highlight reappear.
8. Confirm Dashboard content remains, consistent with the unmapped Pending route.

### Exercise B: rotation with an open flyout

1. Collapse the sidebar and open Orders' flyout.
2. Rotate while it is open.
3. Confirm the popup closes.
4. Confirm collapsed mode and the selected ID remain.
5. Open Orders again: it starts at its root, rather than restoring a temporary flyout path.

### Existing test to debug

The test at [CollapsedNavigationTest.java:64](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/androidTest/java/dev/techlabs/staffplatform/CollapsedNavigationTest.java:64), selectionAndExpandedMenusSurviveRecreation(), establishes expanded-menu and selection state, collapses the sidebar, and selects Completed.

At [CollapsedNavigationTest.java:78](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/androidTest/java/dev/techlabs/staffplatform/CollapsedNavigationTest.java:78), scenario.recreate() requests Activity recreation. It tests the state-retention lifecycle path without physically rotating the display or validating orientation-specific geometry.

The checks at test lines 79–87 verify:

- Orders' collapsed selection indicator.
- selectedNavigation remains orders.completed.
- sidebarExpanded remains false.
- expandedMenus still contains orders.
- Re-expanding reveals the selected Completed row.

Debug that test to observe its recreation path, then use physical rotation separately for window/layout behavior. No tests were executed or changed while creating this documentation.

## Journey tracking

| Journey | Documentation |
|---|---|
| 1. Application launch and shell initialization | [Launch guide](code-tracing-launch.md) |
| 2. Hamburger click and sidebar expansion/collapse | [Sidebar toggle guide](code-tracing-sidebar-toggle.md) |
| 3. Expanded sidebar submenu interaction | [Expanded submenu guide](code-tracing-expanded-submenus.md) |
| 4. Navigation selection and Fragment replacement | [Fragment navigation guide](code-tracing-fragment-navigation.md) |
| 5. Collapsed sidebar flyout interaction | [Flyout guide](code-tracing-collapsed-flyout.md) |
| 6. Activity recreation and ViewModel state retention | This document |

All six journeys are documented. Only Markdown documentation was added for Journeys 5 and 6; application source, tests, configuration, and Git history were not changed.
