# Journey 4: Navigation selection and Fragment replacement

Inspected against the Java/XML source on 5 November 2026. Source links and debugger locations refer to that snapshot; subsequent edits may move lines.

Previous journey: [Expanded sidebar submenu interaction](code-tracing-expanded-submenus.md).

This journey follows a navigation ID from a click or an existing test through the ViewModel, the Activity's observer, and FragmentManager. It distinguishes sidebar selection from the Fragment actually displayed.

## 1. Understand the current routing boundary first

The Activity's switch at [MainActivity.java:152](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:152) recognizes three exact IDs:

| Selected ID | Destination class | Construction line |
|---|---|---|
| dashboard | DashboardFragment | MainActivity line 158 |
| orders | OrdersFragment | MainActivity line 165 |
| settings | SettingsFragment | MainActivity line 172 |
| Anything else, including orders.pending | No replacement scheduled | MainActivity lines 175–178 |

The definitions in [NavigationProvider.java:21](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationProvider.java:21) give Orders children, and Settings also has children at provider line 44.

Consequently, the current sidebar behaves as follows:

| User interaction | Action taken |
|---|---|
| Click Dashboard | Select dashboard |
| Click Orders while expanded | Toggle Orders' child rows |
| Click Settings while expanded | Toggle Settings' child rows |
| Select Pending | Select orders.pending; no matching Fragment route |
| Click a parent while collapsed | Open a flyout; covered in Journey 5 |

There is currently no ordinary sidebar parent click that selects the bare orders or settings ID. Their Fragment mappings exist and are exercised programmatically by the existing test.

Do not expect clicking Orders to create OrdersFragment. That would describe behavior the current renderer does not implement.

## 2. The normal click entry point

**Framework event callback:** Android dispatches a row click to the listener registered at [navigation/SidebarRenderer.java:44](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:44).

For a leaf, the branch at [navigation/SidebarRenderer.java:45](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:45) calls:

```java
listener.onNavigate(item.getId());
```

This is an ordinary synchronous Java interface call from the renderer into the implementation created by MainActivity.

At [MainActivity.java:83](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:83):

```java
public void onNavigate(String navigationId) {
    viewModel.selectNavigation(navigationId);
}
```

For Dashboard, navigationId is "dashboard". For Pending, it is "orders.pending".

The renderer knows the item and emits its ID. The ViewModel stores that ID. The Activity owns the mapping from an ID to a Fragment class.

A Fragment is a framework-managed component with its own lifecycle and View hierarchy, hosted inside an Activity. It is not another Activity and does not create a separate application window.

## 3. The ViewModel publishes selection state

**Synchronous Java call:** [MainViewModel.java:37](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:37).

```java
public void selectNavigation(String navigationId) {
    selectedNavigation.setValue(navigationId);
}
```

At line 38, the string becomes the current value of selectedNavigation.

This method does not instantiate a Fragment, perform tree lookup, or validate whether the Activity has a route for the ID.

It also does not change:

- sidebarExpanded;
- expandedMenus.

Calling setValue() with the same ID again still produces a LiveData version update. LiveData does not automatically suppress equal String values. The Activity's Fragment-class checks provide the separate guard against replacing an already displayed destination.

## 4. LiveData invokes the selected-navigation observer

**LiveData notification:** the observer was registered during onCreate() at [MainActivity.java:139](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:139).

```java
viewModel.getSelectedNavigation().observe(this, selectedId -> {
    // Render sidebar and choose destination.
});
```

The Activity is the LifecycleOwner. While it is at least STARTED, the observer is active.

For a normal visible-screen click, selectNavigation() runs on the main thread and uses setValue(). The observer is therefore invoked synchronously before setValue() returns. No background thread is created.

At [MainActivity.java:141](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:141), the observer logs the received selectedId. At [MainActivity.java:144](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:144), it calls renderSidebar.run() before checking Fragment mappings.

This ordering means the sidebar's selection styling is updated in Java even if the selected ID has no Fragment mapping. Pixel drawing still occurs through Android's subsequent View traversal.

If the Activity is stopped, the observer is inactive. A changed ID can be retained without immediate routing; it is delivered when the owner becomes active again. This is why an asleep or keyguard-covered device can invalidate a test's assumption that selecting an ID immediately changes the Fragment.

The same observer also receives the initial "dashboard" value during launch. That is the first-use path described in Journey 1.

## 5. Find the Fragment currently hosted in mainContent

**Synchronous Java call:** [MainActivity.java:146](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:146).

```java
Fragment currentFragment =
        getSupportFragmentManager()
                .findFragmentById(R.id.mainContent);
```

getSupportFragmentManager() returns the AndroidX FragmentManager associated with this AppCompatActivity. findFragmentById() asks it for the Fragment associated with that container ID.

The container is declared at [activity_staff_shell.xml:62](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/activity_staff_shell.xml:62):

```xml
<androidx.fragment.app.FragmentContainerView
    android:id="@+id/mainContent"
    android:layout_width="0dp"
    android:layout_height="match_parent"
    android:layout_weight="1" />
```

These are different objects:

| Object | Responsibility |
|---|---|
| FragmentContainerView | A ViewGroup occupying the shell's main content area |
| DashboardFragment / OrdersFragment / SettingsFragment | Lifecycle-managed content component |
| Fragment's root View | The actual layout returned by onCreateView() |
| FragmentManager | Attaches, removes, restores, and advances Fragments through their lifecycles |

On a fresh launch before the first transaction, currentFragment is null. After Dashboard's transaction executes, it is a DashboardFragment.

## 6. The switch chooses one of three outcomes

### Outcome A: Already showing the requested class

For dashboard, [MainActivity.java:155](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:155) checks:

```java
if (currentFragment instanceof DashboardFragment) {
    return;
}
```

Orders and Settings have equivalent guards at lines 162 and 169.

This return exits the observer lambda, not the Activity or application. Sidebar rendering has already happened, but no new Fragment is constructed and no transaction is committed.

For example, clicking Dashboard while Dashboard is displayed updates LiveData, invokes the observer, rerenders navigation, and then returns here.

The guard checks the current Fragment's class, not whether the ID equals the previously selected string. This implementation has no destination arguments to compare.

### Outcome B: A mapped ID needs a different Fragment

If selectedId is "orders" and currentFragment is DashboardFragment, the Activity executes [MainActivity.java:165](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:165):

```java
destination = new OrdersFragment();
```

This constructor call is synchronous Java object creation. It does not itself inflate fragment_orders.xml or attach the component to the Activity.

All three Fragment classes have public empty constructors at line 19. They permit normal construction and support framework recreation.

The local destination variable is declared as Fragment, but it references the concrete OrdersFragment object.

### Outcome C: No mapping exists

For "orders.pending", the default branch at [MainActivity.java:175](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:175) logs:

```text
No Fragment mapped yet: orders.pending
```

It then returns. selectedNavigation remains "orders.pending"; the existing Fragment stays displayed.

This is an explicit current limitation: selectedNavigation and the visible Fragment are not guaranteed to describe the same destination for unmapped submenu IDs. The observer does not roll back the selection.

## 7. A transaction describes replacement

For Outcome B, the observer reaches [MainActivity.java:181](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:181):

```java
getSupportFragmentManager()
        .beginTransaction()
        .replace(R.id.mainContent, destination)
        .commit();
```

Read this as four operations:

1. Obtain the Activity's FragmentManager.
2. Create a FragmentTransaction that collects requested operations.
3. Record that mainContent should contain destination instead of its current Fragment.
4. Schedule the transaction by calling commit().

replace() does not replace the shell layout or Activity. It replaces Fragment content associated with mainContent. The top bar and sidebar are outside that container and remain present.

No addToBackStack() call appears in this transaction. Replacements do not create a Fragment navigation history that Back can pop to restore the previous destination.

The current code constructs a new destination instance when switching to another class. It does not maintain a cached instance for each sidebar destination.

## 8. commit() creates an execution boundary

**Java call now; framework work later.**

commit() at [MainActivity.java:184](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:184) schedules execution on the main thread. It does not guarantee that the new Fragment's View exists when it returns.

After commit() returns:

```text
observer returns
  → setValue() returns
    → selectNavigation() returns
      → click callback returns
```

The new selected ID can already be read while the old Fragment is still present pending transaction execution.

A debugger inspection of findFragmentById() immediately after commit() may therefore still find the old Fragment. That alone is not evidence that replacement failed.

Later, FragmentManager executes the queued work and invokes Fragment lifecycle methods. This asynchronous scheduling still runs on the main thread; it does not imply a background thread.

## 9. FragmentManager creates the new content View

For an ordinary settled replacement while the Activity is resumed, the outgoing Fragment moves down its lifecycle and the incoming Fragment moves up.

A simplified incoming path is:

```text
constructor — already called by MainActivity
  → onAttach()
  → onCreate()
  → onCreateView()
  → onViewCreated()
  → onStart()
  → onResume()
```

The outgoing Fragment normally passes through onPause(), onStop(), onDestroyView(), onDestroy(), and onDetach() when removed without a back-stack entry.

These are lifecycle concepts; the exact interleaving between outgoing and incoming callbacks depends on FragmentManager's execution and effects. The application classes currently override only onCreateView(), so the other steps do not have custom source methods to break on.

OrdersFragment's actual callback is at [features/orders/OrdersFragment.java:25](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/orders/OrdersFragment.java:25). It logs at line 30 and returns:

```java
return inflater.inflate(
        R.layout.fragment_orders,
        container,
        false
);
```

The parameters mean:

- inflater constructs Views from XML.
- container is the intended parent supplied by FragmentManager.
- false asks the inflater to build the root View without attaching it itself; FragmentManager manages attachment.

The layout at [fragment_orders.xml:2](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/fragment_orders.xml:2) produces a vertical LinearLayout, an "Orders" heading at line 12, and "Orders module initialized" at line 21.

The equivalent paths are:

| Fragment callback | Layout |
|---|---|
| [features/dashboard/DashboardFragment.java:32](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/dashboard/DashboardFragment.java:32) | [fragment_dashboard.xml:2](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/fragment_dashboard.xml:2) |
| [features/orders/OrdersFragment.java:32](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/orders/OrdersFragment.java:32) | [fragment_orders.xml:2](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/fragment_orders.xml:2) |
| [features/settings/SettingsFragment.java:32](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/settings/SettingsFragment.java:32) | [fragment_settings.xml:2](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/fragment_settings.xml:2) |

Returning a View from onCreateView() is followed by framework attachment, measurement, layout, and drawing. It is not the same operation as new OrdersFragment().

## Execution diagram

```mermaid
sequenceDiagram
    participant User
    participant Row as Sidebar row
    participant VM as MainViewModel
    participant LD as LiveData
    participant Activity as MainActivity observer
    participant FM as FragmentManager
    participant Fragment as Destination Fragment

    User->>Row: Click leaf
    Row->>VM: onNavigate callback → selectNavigation(id)
    VM->>LD: setValue(id)
    LD->>Activity: Notify active observer synchronously
    Activity->>Activity: renderSidebar.run()
    Activity->>FM: findFragmentById(mainContent)
    alt Existing Fragment has requested class
        Activity->>Activity: Return without transaction
    else ID has no mapping
        Activity->>Activity: Log and return
    else Different mapped destination
        Activity->>Fragment: new destination instance
        Activity->>FM: beginTransaction().replace(...).commit()
        Note over Activity,FM: commit schedules work; observer returns
        FM->>Fragment: Later lifecycle dispatch, including onCreateView()
        Fragment->>Fragment: Inflate destination XML
    end
```

## Exact debugger route: normal sidebar interaction

Start a fresh Debug session with the tablet awake and unlocked. Let initial Dashboard creation finish before clicking.

| Breakpoint | Inspect |
|---|---|
| [navigation/SidebarRenderer.java:45](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:45) | item.getId(), item.hasChildren(), expanded |
| [navigation/SidebarRenderer.java:46](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:46) | Confirm the leaf branch; Orders itself will not enter it |
| [MainActivity.java:84](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:84) | navigationId and the captured viewModel |
| [MainViewModel.java:38](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:38) | navigationId; old selectedNavigation.getValue() before executing setValue() |
| [MainActivity.java:141](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:141) | New selectedId; call stack back through LiveData to setValue() |
| [MainActivity.java:144](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:144) | Sidebar rendering begins before destination lookup |
| [MainActivity.java:152](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:152) | currentFragment, currentFragment.getClass().getSimpleName() when non-null, selectedId |
| [MainActivity.java:155](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:155) | Dashboard reuse guard; Step Over to observe the early return |
| [MainActivity.java:177](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:177) | Unmapped submenu branch; no commit should follow |

A breakpoint stops before executing its line. At ViewModel line 38, the field still contains the old value. Stepping over setValue() normally executes the active observer, including any transaction scheduling, before control returns.

### Exercise A: observe a selection without replacement

1. From Dashboard, expand Orders and select Pending.
2. At the observer, confirm selectedId is "orders.pending".
3. Confirm currentFragment is still DashboardFragment.
4. Follow the default branch and resume.
5. Confirm Pending's sidebar selection changes while Dashboard content remains.

### Exercise B: observe the existing-Fragment guard

1. After Exercise A, click Dashboard.
2. selectedId becomes "dashboard".
3. The observer rerenders and finds the existing DashboardFragment.
4. The guard returns without creating another DashboardFragment.

## Exact debugger route: actual Orders and Settings replacements

Use the existing instrumentation test [CollapsedNavigationTest.java:91](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/androidTest/java/dev/techlabs/staffplatform/CollapsedNavigationTest.java:91), existingFragmentMappingsStillWork(), to trace mapped IDs the current parent-row UI does not select.

In Android Studio, choose **Debug** for that individual test, with the tablet connected and unlocked. This is a suggested exercise; no tests were executed or changed when writing this guide.

The test calls selectNavigation("orders") at [CollapsedNavigationTest.java:98](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/androidTest/java/dev/techlabs/staffplatform/CollapsedNavigationTest.java:98), then Settings at line 102 and Dashboard at line 106. These execute inside scenario.onActivity(), on the main thread.

Add these breakpoints:

| Breakpoint | Inspect |
|---|---|
| [CollapsedNavigationTest.java:98](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/androidTest/java/dev/techlabs/staffplatform/CollapsedNavigationTest.java:98) | model's selected ID; initial Fragment before the first replacement |
| [MainActivity.java:162](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:162) | selectedId == "orders"; currentFragment is initially DashboardFragment |
| [MainActivity.java:165](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:165) | Step Over to construct destination; confirm destination is OrdersFragment |
| [MainActivity.java:184](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:184) | destination object and mainContent container ID before scheduling |
| [features/orders/OrdersFragment.java:30](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/orders/OrdersFragment.java:30) | Framework callback; inspect inflater, container, savedInstanceState, and the call stack |
| [features/orders/OrdersFragment.java:32](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/orders/OrdersFragment.java:32) | XML inflation; Step Over/Out to observe the returned root View |
| [CollapsedNavigationTest.java:100](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/androidTest/java/dev/techlabs/staffplatform/CollapsedNavigationTest.java:100) | FragmentManager now finds OrdersFragment |
| [MainActivity.java:172](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:172) | Construction of SettingsFragment after selecting "settings" |
| [features/settings/SettingsFragment.java:30](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/settings/SettingsFragment.java:30) | Settings' View creation callback |
| [MainActivity.java:158](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:158) | Dashboard construction when returning from another Fragment |
| [features/dashboard/DashboardFragment.java:30](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/features/dashboard/DashboardFragment.java:30) | Dashboard's new View creation callback |

The test deliberately calls executePendingTransactions() at lines 99, 103, and 107. That drains pending Fragment transactions synchronously for deterministic assertions.

Therefore, when debugging this test, onCreateView() can appear under executePendingTransactions() in the stack. During ordinary application clicks, the app does not call that method; FragmentManager processes committed work through its scheduled execution.

Do not add executePendingTransactions() to production code merely to make a debugger observation immediate.

All three constructors have empty bodies, so a normal executable-line breakpoint inside them may not bind. Break on the Activity's new expression, or use a constructor method breakpoint if necessary.

## Variables to inspect without changing execution state

| Frame | Useful expression |
|---|---|
| Row listener | item.getId() |
| Row listener | item.hasChildren() |
| ViewModel selectNavigation | selectedNavigation.getValue() |
| Activity observer | selectedId |
| Activity observer | currentFragment |
| Activity observer, after constructing destination | destination.getClass().getSimpleName() |
| Activity observer | getSupportFragmentManager().findFragmentById(R.id.mainContent) |
| Fragment onCreateView | container.getId() |
| Fragment onCreateView | savedInstanceState |
| Existing test lambda | model.getExpandedMenus().getValue() |
| Any frame | Thread.currentThread().getName() |

If you need to compare identity, inspect debugger object IDs or evaluate System.identityHashCode(currentFragment) when it is non-null. The reuse guard preserves that instance; switching away and back constructs another instance in this implementation.

Avoid evaluating selectNavigation(), commit(), or executePendingTransactions() solely as an inspection expression: each changes execution state.

## State and UI checklist

| Concern | Behavior in this journey |
|---|---|
| selectedNavigation | Written by selectNavigation() |
| sidebarExpanded | Retained |
| expandedMenus | Retained |
| Selected-navigation observer | Notified while active |
| Sidebar rendering | Happens before routing checks |
| Mapped, different destination | New Fragment instance and scheduled replacement |
| Already showing matching class | No replacement |
| Unmapped ID | Selection retained; existing Fragment remains |
| Activity/top bar/sidebar shell | Remain present during content replacement |
| Fragment back stack | No entry added by this transaction |
| Activity lifecycle | Ordinary Fragment replacement does not recreate MainActivity |
| Fragment lifecycle | Managed separately by FragmentManager |

The key debugging checkpoints are the selected string, the currently hosted Fragment, and whether a transaction was merely scheduled or has already executed. They represent related stages, not one indivisible operation.

Journey 5, collapsed sidebar flyout interaction, remains pending.
