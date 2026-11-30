# StaffPlatform launch: code-tracing sequence

This traces a normal cold launch with a fresh Activity-scoped ViewModel store, no restored Fragment already in `mainContent`, and no authentication gate. The source declares no authentication/session initialization. On recreation, AndroidX may restore a fragment and retain the ViewModel; see the branch note below.

## Level 2 sequence diagram

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant AF as Android Framework
    participant A as MainActivity
    participant VP as ViewModelProvider
    participant VM as MainViewModel
    participant LD as LiveData
    participant NAV as NavigationProvider / SidebarRenderer
    participant FM as FragmentManager
    participant F as DashboardFragment

    User->>AF: Tap launcher icon
    AF->>A: Construct MainActivity
    AF->>A: onCreate(savedInstanceState)
    activate A
    A->>A: super.onCreate(savedInstanceState)
    A->>A: WindowCompat.enableEdgeToEdge(getWindow())
    A->>A: setContentView(activity_staff_shell)
    Note right of A: XML hierarchy inflated, mainContent is empty
    A->>VP: new ViewModelProvider(this).get(MainViewModel.class)
    alt Fresh Activity store
        VP->>VM: Construct MainViewModel()
        activate VM
        VM->>VM: Initialize LiveData: true / dashboard / empty set
        VM-->>VP: Return MainViewModel instance
        deactivate VM
    else Retained Activity store
        Note over VP,VM: Provider reuses the existing Activity-scoped instance
    end
    VP-->>A: Return Activity-scoped ViewModel
    A->>NAV: NavigationProvider.getSidebarItems()
    NAV-->>A: Dashboard, Orders, Settings tree
    A->>A: Find navigationContainer, create click listener and render Runnable
    A->>LD: observe(this, expandedMenus observer)
    A->>LD: observe(this, selectedNavigation observer)
    A->>LD: observe(this, sidebarExpanded observer)
    A->>A: Install hamburger click listener and window-insets listener
    A-->>AF: Return from onCreate()

    AF->>A: onStart()
    A->>A: super.onStart()
    Note over A,LD: Activity lifecycle reaches STARTED,<br/>lifecycle-bound observers are now eligible
    Note over A,LD: With the owner STARTED and seeded values,<br/>each observer receives its latest value
    LD-->>A: expandedMenus = empty set
    A->>NAV: renderSidebar.run() -> SidebarRenderer.render(...)
    NAV->>NAV: Remove rows, inflate and add Dashboard, Orders, Settings
    NAV-->>A: Sidebar rows attached to navigationContainer
    LD-->>A: selectedNavigation = dashboard
    A->>NAV: renderSidebar.run()
    NAV-->>A: Sidebar rendered with Dashboard highlighted
    A->>FM: findFragmentById(mainContent)
    alt No matching fragment (cold start or different destination)
        FM-->>A: No matching current fragment
        A->>F: new DashboardFragment()
        A->>FM: beginTransaction().replace(mainContent, F).commit()
    else Matching fragment already exists
        FM-->>A: Existing destination fragment
        Note over A,FM: Selected observer returns without queuing a replacement
    end
    Note over A,FM: Synchronous calls enqueue transaction, commit does not mean<br/>the fragment view is already created or visible
    LD-->>A: sidebarExpanded = true
    A->>A: Set sidebar width to 220dp in pixels
    A->>NAV: renderSidebar.run()
    NAV-->>A: Sidebar regenerated in expanded form

    Note over AF,FM: Deferred FragmentManager execution occurs on its host/main thread,<br/>exact interleaving with lifecycle dispatch is AndroidX/runtime-dependent
    AF->>FM: Execute pending replace transaction
    activate FM
    FM->>F: Attach/create fragment and request onCreateView(inflater, container, state)
    activate F
    F->>F: Inflate fragment_dashboard
    F-->>FM: Return Dashboard view
    FM-->>AF: Fragment view placed in mainContent
    deactivate F
    deactivate FM
    AF->>A: onResume()
    A->>A: super.onResume(), then log lifecycle callback
    A-->>AF: Return from onResume()
    AF-->>User: Resumed shell can receive input, Dashboard is displayed after layout/draw
    deactivate A
```

## Numbered walkthrough

1. **Launcher resolution and construction.** Android resolves the tapped icon through the manifest's `MAIN`/`LAUNCHER` intent filter and constructs `MainActivity`. Framework construction precedes lifecycle callback delivery; the Activity has no declared constructor.
2. **Framework callback boundary: `onCreate(Bundle)`.** Android calls `MainActivity.onCreate()`. `super.onCreate(savedInstanceState)` first delegates to AppCompat/framework setup; then the app logs, enables edge-to-edge, and calls `setContentView(R.layout.activity_staff_shell)` synchronously. The XML inflates the top bar, sidebar, navigation container, and empty `FragmentContainerView`.
3. **ViewModel acquisition.** `new ViewModelProvider(this).get(MainViewModel.class)` is ordinary synchronous Java/API execution from `onCreate()`. For a fresh store, provider machinery invokes `MainViewModel()`; its field initializers create `MutableLiveData(true)`, `MutableLiveData("dashboard")`, and `MutableLiveData(Collections.emptySet())` before the constructor body logs. With a retained store, it returns the existing ViewModel and does not construct a second one.
4. **Navigation data and listeners.** `NavigationProvider.getSidebarItems()` synchronously builds the Dashboard, Orders (with Pending/Preparing/Completed children), and Settings (General/Printing) tree. `MainActivity` finds `navigationContainer`, creates callbacks, and defines `renderSidebar`. Sidebar rows are generated later by `SidebarRenderer.render()` and `renderLevel()` / `createRow()`, which inflate `item_sidebar.xml`, attach click listeners, and add rows.
5. **Observer registration.** `getExpandedMenus().observe(this, ...)`, `getSelectedNavigation().observe(this, ...)`, and `getSidebarExpanded().observe(this, ...)` are called in this order while `onCreate()` runs. These calls register lifecycle-bound observers. They do not invoke the lambdas at this point because the Activity has not reached `STARTED`.
6. **Remaining synchronous `onCreate()` setup.** The hamburger click listener is installed. The sidebar observer body, when eventually delivered, will update its width based on density and render it. The insets listener is installed. `onCreate()` returns; Android can now advance the Activity.
7. **Framework callback boundary: `onStart()`.** Android invokes `MainActivity.onStart()`, whose `super.onStart()` runs before the app's log statement. As the owner moves to `STARTED`, LiveData's lifecycle-bound observers can become active and receive the values already present. Do not confuse registration at step 5 with delivery here.
8. **Initial sidebar data.** The expanded-menu observer receives the current empty set (no menu expanded) and calls `renderSidebar.run()`. `SidebarRenderer.render()` clears the container and recursively adds visible top-level rows. Since sidebar state is true, labels show and no child rows are expanded.
9. **Initial selection and fragment request.** The selected-navigation observer receives `dashboard`, renders selection, asks FragmentManager for the current fragment, creates a `DashboardFragment`, and calls `beginTransaction().replace(...).commit()`. The fragment object is constructed synchronously, but `commit()` only submits the transaction.
10. **Sidebar width.** The sidebar-expanded observer receives `true`, converts 220dp to pixels using display density, updates layout params, and renders rows again. The initial shell XML already declares 220dp, but the observer applies the state explicitly.
11. **FragmentManager boundary.** FragmentManager executes the queued transaction later on the host/main thread. `DashboardFragment.onCreateView()` inflates `fragment_dashboard.xml` and returns the view. The app source does not call `executePendingTransactions()` or use `commitNow()`.
12. **Framework callback boundary: `onResume()`.** Android calls `MainActivity.onResume()`; `super.onResume()` executes before its log. After resume and view traversal/draw, the visible screen is the shell with Dashboard selected and its content. Resume is the lifecycle state that permits normal user interaction, though the exact first drawn frame is a rendering event beyond these source callbacks.

### Branches and uncertainty

- **Fresh launch (diagram path):** LiveData initial values are `true`, `"dashboard"`, and an empty set; a newly obtained ViewModel is constructed; selected navigation requests the Dashboard fragment.
- **Configuration recreation:** AndroidX may return the retained Activity-scoped `MainViewModel` with current state. FragmentManager may restore `mainContent`. The selected observer still receives current `selectedNavigation`; the code checks `findFragmentById()` and returns without replacing when the corresponding fragment already exists. If a different/absent destination exists, it queues the matching replacement.
- **Process recreation:** ViewModel state is not saved by the code. New ViewModel defaults apply. Fragment restoration may be performed by FragmentManager; exact interaction with selection and restoration must be confirmed on the AndroidX version/runtime.
- **Navigation children:** Orders/Settings submenu leaf IDs are currently not mapped to fragments in `MainActivity`; selecting one reaches the default case and returns. No submenu is selected at initial startup.
- **No authentication/session path:** No Application subclass, auth repository, session check, or login branch appears in the inspected manifest or startup classes.
- **Ordering that source alone cannot prove:** The observer registrations occur in known order, but exact dispatch ordering among the three LiveData observers and exact transaction execution relative to Activity/Fragment lifecycle callbacks depends on AndroidX internals and scheduling. The diagram marks delivery and fragment execution as lifecycle/deferred work rather than asserting that `commit()` immediately creates the view. Runtime experiment: filter Logcat by `MainActivity`, `MainViewModel`, and `DashboardFragment`; add timestamped logs at each observer's first line and just before/after `commit()`, and add temporary Fragment `onAttach`, `onCreate`, `onCreateView`, `onStart`, and `onResume` logs. Compare with Activity lifecycle logs and repeat cold launch versus rotation. Use frame/system tracing to identify first draw.

## Detailed execution table

| Step | Caller | Method / Callback | Execution Type | Result |
|---:|---|---|---|---|
| 1 | User / launcher | Tap app icon; resolve `MAIN` + `LAUNCHER` | Android intent resolution | `MainActivity` is selected from manifest |
| 2 | Android Framework | `MainActivity` construction | Framework object creation | Activity instance exists; no app constructor is declared |
| 3 | Android Framework | `MainActivity.onCreate(Bundle)` | Framework callback | App startup callback begins |
| 4 | `MainActivity` | `super.onCreate(savedInstanceState)` | Synchronous Java/framework delegation | AppCompat and Activity base setup runs |
| 5 | `MainActivity` | `WindowCompat.enableEdgeToEdge(getWindow())` | Synchronous Java call | Window configured for edge-to-edge layout |
| 6 | `MainActivity` | `setContentView(R.layout.activity_staff_shell)` | Synchronous call with XML inflation | Root shell views exist, including empty `mainContent` |
| 7 | `MainActivity` | `new ViewModelProvider(this).get(MainViewModel.class)` | Synchronous provider/API call | Activity-scoped ViewModel returned |
| 8 | Provider | `MainViewModel()` (fresh store only) | Synchronous constructor call | Three LiveData values initialized; constructor logs |
| 9 | `MainActivity` | `NavigationProvider.getSidebarItems()` | Synchronous Java call | Navigation tree created |
| 10 | `MainActivity` | `findViewById`, callback/Runnable creation | Synchronous UI setup | Navigation container and render behavior prepared |
| 11 | `MainActivity` | `LiveData.observe(this, observer)` x3 | Synchronous registration | Observers stored; no initial lambda yet while owner below `STARTED` |
| 12 | `MainActivity` | Set click and insets listeners | Synchronous UI setup | Controls ready for later input/insets |
| 13 | Android Framework | `MainActivity.onStart()` | Framework callback | Activity begins visible lifecycle; `super` runs first |
| 14 | Lifecycle / LiveData | `Observer.onChanged(emptySet)` | Lifecycle-triggered LiveData notification | Sidebar render starts with no expanded menus |
| 15 | Observer lambda | `renderSidebar.run()` -> `SidebarRenderer.render()` | Synchronous Java/UI calls on main thread | Existing rows cleared and top-level rows inflated/added |
| 16 | Lifecycle / LiveData | `Observer.onChanged("dashboard")` | Lifecycle-triggered LiveData notification | Initial selected ID processed |
| 17 | Selected observer | `renderSidebar.run()` | Synchronous Java/UI calls | Dashboard row highlighted |
| 18 | Selected observer | `FragmentManager.findFragmentById(mainContent)` | Synchronous query | Existing fragment checked; cold-launch assumption returns none |
| 19 | Selected observer | `new DashboardFragment()` | Synchronous constructor | Fragment Java object exists; its view does not yet exist |
| 20 | Selected observer | `beginTransaction().replace(...).commit()` | Synchronous API calls, deferred effect | Replacement is enqueued; `onCreateView()` is not guaranteed to have run when `commit()` returns |
| 21 | Lifecycle / LiveData | `Observer.onChanged(true)` | Lifecycle-triggered LiveData notification | Expanded sidebar state applied |
| 22 | Sidebar observer | `sidebar.setLayoutParams(params)` and `renderSidebar.run()` | Synchronous main-thread UI calls | Width set to 220dp in pixels; expanded rows regenerated |
| 23 | FragmentManager / main thread | Execute pending transaction | Deferred Fragment operation | Dashboard fragment is attached to `mainContent`; precise ordering is runtime-dependent |
| 24 | FragmentManager | `DashboardFragment.onCreateView(inflater, container, state)` | Fragment lifecycle callback | `fragment_dashboard.xml` inflated and view returned |
| 25 | Android Framework | `MainActivity.onResume()` | Framework callback | `super.onResume()` then Activity log; Activity reaches resumed state |
| 26 | UI rendering pipeline | Measure/layout/draw | Asynchronous frame scheduling | Shell and Dashboard pixels become visible; input can be handled in resumed state |

## Learning points through this implementation

### Launcher Activity and framework ownership

`AndroidManifest.xml` maps the launcher intent to `.MainActivity`. The framework owns instantiation and calls lifecycle callbacks. The app does not call `onCreate()`, `onStart()`, or `onResume()` itself.

### Activity constructor versus `onCreate()`

The Activity object must be constructed before Android can invoke `onCreate()`, but `MainActivity` declares no constructor. `onCreate()` is the first Activity lifecycle callback implemented here and is where this app inflates views and wires state. `MainViewModel()` is a different constructor; on a fresh store, ViewModelProvider invokes it while servicing `.get()`.

### `setContentView()` and inflation

`setContentView(R.layout.activity_staff_shell)` parses/inflates the active XML hierarchy synchronously as part of the call. That gives `findViewById()` valid views. The static layout reserves the FragmentContainerView, while sidebar row XML is inflated dynamically each time `SidebarRenderer.render()` rebuilds it. `activity_main.xml` is currently inactive.

### ViewModel creation and retention

The Activity is the ViewModel owner. A fresh Activity store requires a new `MainViewModel`; a configuration change normally reuses the store and returns the same ViewModel object. `onCreate()` still runs again on the recreated Activity, so observers are registered again for the new Activity lifecycle. The ViewModel contains ordinary in-memory LiveData and does not implement saved-state persistence.

### LiveData registration and delivery

`observe(this, ...)` adds observers tied to the Activity LifecycleOwner. The three LiveData instances already hold values from field initialization. LiveData waits until the owner is active (`STARTED` or `RESUMED`) before delivering; it then supplies the latest value. The callback body runs on the main thread for `setValue` and lifecycle activation. Future clicks call `setValue()` through ViewModel methods, causing subsequent observer deliveries while active.

### Fragment object, transaction, and view

`new DashboardFragment()` is an ordinary constructor call inside the selected-navigation observer. `replace(...).commit()` schedules the FragmentManager operation. Later FragmentManager lifecycle work creates/attaches the Fragment and invokes `onCreateView()`. The view comes from `fragment_dashboard.xml`. `commit()` returning is not evidence that the view is already attached or drawn.

### UI initialization and interaction

The Activity sets its listeners during `onCreate()`. The initial LiveData deliveries update selected navigation, sidebar width, and generated rows when lifecycle activation occurs. The Activity reaches `RESUMED` after `onStart()`; final pixels appear as the rendering pipeline draws. Lifecycle logs establish state transitions, not a guaranteed timestamp for the first frame.

## Source references

| Startup fact | Source location |
|---|---|
| Launcher resolution | [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml#L14-L23) |
| `onCreate`, `setContentView`, ViewModel lookup and observer registration order | [`MainActivity.java`](../../../app/src/main/java/dev/techlabs/staffplatform/MainActivity.java#L41-L115) |
| Selected ID mapping, existing-fragment check, `commit()` | [`MainActivity.java`](../../../app/src/main/java/dev/techlabs/staffplatform/MainActivity.java#L139-L185) |
| Listeners, sidebar observer, insets callback, lifecycle methods | [`MainActivity.java`](../../../app/src/main/java/dev/techlabs/staffplatform/MainActivity.java#L267-L366) |
| Initial values, constructor, mutators | [`MainViewModel.java`](../../../app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java#L12-L62) |
| Navigation items and nested children | [`NavigationProvider.java`](../../../app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationProvider.java#L9-L62), [`NavigationItem.java`](../../../app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationItem.java#L7-L54) |
| Dynamic sidebar rendering and XML row inflation | [`SidebarRenderer.java`](../../../app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java#L28-L99), [`item_sidebar.xml`](../../../app/src/main/res/layout/item_sidebar.xml) |
| Active Activity shell | [`activity_staff_shell.xml`](../../../app/src/main/res/layout/activity_staff_shell.xml) |
| Inactive alternative Activity layout | [`activity_main.xml`](../../../app/src/main/res/layout/activity_main.xml) |
| Dashboard fragment callback and layout | [`DashboardFragment.java`](../../../app/src/main/java/dev/techlabs/staffplatform/features/dashboard/DashboardFragment.java#L15-L37), [`fragment_dashboard.xml`](../../../app/src/main/res/layout/fragment_dashboard.xml) |

## Validation notes

- Level 1 condenses the same path shown above: icon intent, Activity creation, shell setup, ViewModel state, lifecycle activation, selected Dashboard, deferred Fragment work, resume.
- Names, initial values, active layout, observer registration order, fragment mapping, and `commit()` call are taken from source. No extra initialization/authentication component is present in the inspected startup path.
- The diagrams label lifecycle callbacks as framework-originated and helper/observer work as synchronous application calls. LiveData delivery is shown only after lifecycle activation; fragment creation is downstream of deferred commit.
- Exact callback/notification/transaction interleaving and first-frame timing are deliberately called out as runtime-dependent. Verify using the Logcat experiment above.
- Mermaid uses the standard `sequenceDiagram`, `autonumber`, activation, and `opt` constructs. Participant count is eight to preserve actual boundaries in the detailed trace; on a tablet, use horizontal scrolling or Mermaid's viewer zoom. The conceptual diagram is intentionally limited to six participants.
