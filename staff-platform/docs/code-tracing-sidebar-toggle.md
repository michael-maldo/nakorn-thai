# Journey 2: Hamburger click and sidebar expansion/collapse

This guide traces the existing Java/XML implementation inspected on 3 November 2026. It covers only the hamburger interaction. Source links use the line numbers from that inspection; later code edits may move them.

Previous journey: [Application launch and shell initialization](code-tracing-launch.md).

## Starting point and expected result

Start with the Activity visible, resumed, and the tablet awake and unlocked. Wait for launch initialization to finish before clicking.

On a fresh launch, the state is:

| State | Value |
|---|---|
| `sidebarExpanded` | `true` |
| `selectedNavigation` | `"dashboard"` |
| `expandedMenus` | Empty set |
| Sidebar width | 220dp |
| Main content | Dashboard Fragment |

One hamburger click changes `sidebarExpanded` to `false`, sets the sidebar width to 72dp, and rebuilds its rows as top-level icons. A second click reverses that operation.

The hamburger changes presentation state. It does not change the selected navigation ID or the set of expanded menu IDs.

## Execution vocabulary

| Kind | Meaning in this journey |
|---|---|
| Framework event callback | Android dispatches a button click to the registered listener on the main/UI thread. |
| Synchronous Java call | Your code invokes another method directly on the same thread. |
| LiveData notification | LiveData invokes the active Activity's observer. With `setValue()` here, delivery occurs synchronously during that call. |
| Later framework layout/drawing | Android measures, positions, and draws Views after layout is requested. This is separate from changing Java properties. |

A click listener is an event callback, not an Activity lifecycle callback. Clicking this button does not normally call `onCreate()`, `onStart()`, or `onResume()` again.

## 1. The button and its listener are connected during launch

The button is declared at [activity_staff_shell.xml:19](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/activity_staff_shell.xml:19), with ID `menuToggleButton` at line 20.

During `onCreate()`, [MainActivity.java:267](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:267) retrieves that existing View:

```java
Button menuToggleButton = findViewById(R.id.menuToggleButton);
```

[MainActivity.java:269](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:269) registers the listener:

```java
menuToggleButton.setOnClickListener(v -> {
    Log.d(TAG, "Hamburger clicked");
    viewModel.toggleSidebar();
});
```

Registration stores the callback; it does not execute its body. On a later click, Android passes the clicked Button as `v`. Your listener does not need to use `v` because it changes the ViewModel instead of changing the button.

The lambda captures the `viewModel` local variable created during Activity initialization.

## 2. Android dispatches the click

**Entry point: framework event callback.**

The listener body begins at [MainActivity.java:270](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:270). It logs the click and calls `viewModel.toggleSidebar()` at line 271.

From that point, the application calls are ordinary synchronous Java execution on the main thread.

The listener does not resize the sidebar directly. It asks the state holder to change a value.

## 3. MainViewModel flips the Boolean

**Synchronous Java call:** [MainViewModel.java:28](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:28).

```java
public void toggleSidebar() {
    Boolean current = sidebarExpanded.getValue();
    sidebarExpanded.setValue(!Boolean.TRUE.equals(current));
}
```

At line 29, `getValue()` reads the current state. At line 30:

| Current value | Boolean.TRUE.equals(current) | New value |
|---|---|---|
| `true` | `true` | `false` |
| `false` | `false` | `true` |
| `null` | `false` | `true` |

The null-safe comparison prevents Boolean unboxing from throwing here. In normal application flow this field begins as `true` at [MainViewModel.java:17](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:17) and the toggle stores only non-null values.

Only `sidebarExpanded` receives a new value. Neither `selectedNavigation` nor `expandedMenus` is written.

## 4. setValue() notifies the active observer

The Activity registered its observer at [MainActivity.java:277](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:277):

```java
viewModel.getSidebarExpanded().observe(this, expanded -> {
    // Resize the sidebar and render its rows.
});
```

Here, `this` is the Activity acting as a LifecycleOwner. LiveData delivers updates while its lifecycle is at least STARTED.

Because the user is clicking a visible, resumed Activity and the code uses `setValue()` on the main thread, the observer normally executes **before setValue() returns**. There is no background thread or queued `postValue()` operation in this path.

The call stack can therefore contain:

```text
Button click dispatch
  → MainActivity click lambda
    → MainViewModel.toggleSidebar()
      → MutableLiveData.setValue()
        → LiveData dispatch
          → MainActivity sidebar observer
```

This differs from Journey 1: during launch, lifecycle activation delivers an already stored initial value. Here, an explicit state change triggers notification.

If the Activity is inactive, LiveData retains the latest value and delivers it when the observer becomes active again. That is framework behavior, not something this click handler implements.

## 5. The observer updates the sidebar width

**LiveData notification followed by synchronous Java calls.**

At [MainActivity.java:279](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:279), the observer gets the sidebar's LayoutParams. These describe how its parent should size and position it.

At [MainActivity.java:281](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:281), it reads display density. At [MainActivity.java:283](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:283), it computes the width:

```java
params.width = (int) ((expanded ? 220 : 72) * density);
sidebar.setLayoutParams(params);
```

XML sizes use density-independent pixels, or dp. LayoutParams widths use physical pixels, so the code converts using density and casts to an integer.

For example, at density 2.0:

| Mode | Width in dp | Width in pixels |
|---|---|---|
| Expanded | 220 | 440 |
| Collapsed | 72 | 144 |

The width declared at [activity_staff_shell.xml:46](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/activity_staff_shell.xml:46) is the initial XML value. The observer's runtime LayoutParams become authoritative afterward.

At line 285, `setLayoutParams()` requests layout. It does not guarantee that `sidebar.getWidth()` already equals the new requested width at the next debugger step. The measured width catches up during a subsequent layout pass.

The main Fragment container has width `0dp` and weight `1` at [activity_staff_shell.xml:62](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/activity_staff_shell.xml:62). Its horizontal parent allocates the remaining width to it. Collapsing the sidebar therefore makes more space available to the existing Fragment's View; expanding consumes more space.

The top bar remains outside this horizontal container, so its width does not follow the sidebar width.

## 6. The observer rerenders navigation from current state

At [MainActivity.java:287](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:287), the observer calls:

```java
renderSidebar.run();
```

Despite its name, `Runnable.run()` does not start a thread. This is a synchronous call on the current main thread. No Executor, Handler posting, or Thread.start() is used.

The lambda at [MainActivity.java:93](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:93) reads:

- `getSidebarExpanded().getValue()` at line 95.
- `getExpandedMenus().getValue()` at line 98.
- `getSelectedNavigation().getValue()` at line 107.

It then calls `SidebarRenderer.render()` at line 100.

Notice the distinction between **reading** and **notifying**: reading the other LiveData values does not notify their observers. A hamburger click normally triggers only the sidebarExpanded observer, not the selected-navigation or expanded-menu observers.

## 7. SidebarRenderer rebuilds the visible rows

At [SidebarRenderer.java:33](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:33), the renderer removes existing navigation Views from `navigationContainer`. It then calls `renderLevel()` at line 34.

For each item, `renderLevel()`:

1. Creates a row at line 43.
2. Registers that row's click handler at line 44.
3. Adds it to the container at line 53.
4. Decides whether to recursively render its children at line 54.

The navigation data objects are reused. The row View objects are recreated.

The row is inflated from [item_sidebar.xml:2](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/item_sidebar.xml:2) at [SidebarRenderer.java:64](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:64). Label visibility is set at [SidebarRenderer.java:68](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:68):

```java
label.setVisibility(expanded ? View.VISIBLE : View.GONE);
```

`GONE` removes the label from layout space as well as drawing. It differs from `INVISIBLE`, which would retain its space.

Children are rendered only when this condition at [SidebarRenderer.java:54](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:54) succeeds:

```java
expanded && item.hasChildren() && expandedMenus.contains(item.getId())
```

For collapse, `expanded` is false, so no submenu rows are added. This is more than hiding their labels: those child Views are absent from the rebuilt container.

For expansion, labels return and child rows are rebuilt only for menu IDs already present in `expandedMenus`.

### Why submenu expansion is remembered

Suppose the pre-click state is:

```text
sidebarExpanded = true
expandedMenus = ["orders"]
selectedNavigation = "orders.pending"
```

After collapsing:

```text
sidebarExpanded = false
expandedMenus = ["orders"]          // retained
selectedNavigation = "orders.pending" // retained
```

After expanding again, Orders' children reappear because the renderer reads the retained `"orders"` menu ID.

This illustrates state preservation; the submenu click sequence itself belongs to Journey 3.

## 8. Highlighting is recalculated for the new mode

At [SidebarRenderer.java:82](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:82), the renderer calls [NavigationTree.java:16](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationTree.java:16).

- Expanded mode highlights the exact selected item.
- Collapsed mode also highlights a top-level item whose descendants contain the selection.
- The separate ancestor calculation at renderer line 83 drives the pale ancestor background in expanded mode.

This recalculation uses the same selected navigation ID. A visible highlight can move from a child row to its parent icon without the selection changing.

For the fresh-launch example, Dashboard stays selected in both modes.

## 9. The Java calls return; Android lays out and draws

The synchronous path unwinds:

```text
SidebarRenderer returns
  → renderSidebar.run() returns
    → sidebar observer returns
      → setValue() returns
        → toggleSidebar() returns
          → click listener returns
```

Android then performs the requested layout and drawing work as needed.

There is no Fragment replacement in this path: the selectedNavigation observer is not notified, and the hamburger handler does not call FragmentManager. The existing Fragment's View is resized as its container receives a different share of the available width.

The toggle applies width immediately through LayoutParams; this implementation does not add a width animation.

## State and observer checklist

| Item | Effect of hamburger click |
|---|---|
| `sidebarExpanded` | Flipped |
| `expandedMenus` | Read during rendering; retained |
| `selectedNavigation` | Read during rendering; retained |
| Sidebar-expanded observer | Notified |
| Expanded-menus observer | Not notified by this toggle |
| Selected-navigation observer | Not notified by this toggle |
| Sidebar LayoutParams width | Updated |
| Navigation row Views | Removed and recreated |
| Fragment instance | Retained by this operation |
| Main content space | Reallocated by the parent layout |

## Exact debugger route

Set these breakpoints after understanding the startup breakpoints from Journey 1. Several rendering breakpoints also fire during launch; resume until initialization finishes, then click the hamburger.

| Breakpoint | Inspect before stepping |
|---|---|
| [MainActivity.java:270](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:270) | `v.getId() == R.id.menuToggleButton`; `viewModel.getSidebarExpanded().getValue()`; current thread |
| [MainViewModel.java:29](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:29) | Current LiveData value; Step Over to assign local `current` |
| [MainViewModel.java:30](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:30) | `current`; expression `!Boolean.TRUE.equals(current)` |
| [MainActivity.java:279](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:279) | Observer parameter `expanded`; compare it with the old `current` in the ViewModel frame |
| [MainActivity.java:283](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:283) | `density`; old `params.width`; Step Over to see the requested new width |
| [MainActivity.java:285](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:285) | `params.width`; compare requested width with `sidebar.getWidth()`, which may still reflect the previous layout |
| [MainActivity.java:95](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:95) | Current sidebar state; Step Over through reads of menu IDs and selected ID |
| [SidebarRenderer.java:33](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:33) | `sidebarExpanded`, `selectedId`, `expandedMenus`, `container.getChildCount()` before removal |
| [SidebarRenderer.java:68](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:68) | `expanded`, `item.getId()`; Step Over, then inspect `label.getVisibility()` |
| [SidebarRenderer.java:84](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:84) | `highlighted`, `ancestor`, `selectedId`, `item.getId()` |
| [SidebarRenderer.java:54](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:54) | `expanded`, `depth`, `item.hasChildren()`, `expandedMenus.contains(item.getId())` |
| [MainViewModel.java:30](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:30) again, after Step Over completes | The observer and rendering have already run; verify the main-thread call stack has unwound |

At the observer breakpoint, inspect the stack below the current frame. LiveData dispatch should lead back to `toggleSidebar()` and the button listener. This demonstrates synchronous notification.

Useful non-mutating debugger expressions:

```java
viewModel.getSidebarExpanded().getValue()
viewModel.getExpandedMenus().getValue()
viewModel.getSelectedNavigation().getValue()
navigationContainer.getChildCount()
Thread.currentThread().getName()
```

Some variables exist only in specific frames: use `viewModel` in the Activity's click lambda, and `expandedMenus`, `selectedId`, and `expanded` in the renderer. The Activity's local `viewModel` is not necessarily captured by the width observer itself.

Do not evaluate mutating methods such as `toggleSidebar()` or `renderSidebar.run()` merely to inspect them; doing so changes the state you are trying to trace.

## Hands-on exercise

1. Launch the app in Debug with the tablet awake and unlocked.
2. Let startup complete. Note the selected ID and expanded-menu set.
3. Click the hamburger once.
4. Follow the Boolean from `current == true` to observer `expanded == false`.
5. Check the requested width changes from 220dp-equivalent pixels to 72dp-equivalent pixels.
6. Confirm the rebuilt rows have hidden labels and no submenu rows.
7. Resume execution and observe the main content gain width.
8. Click again. Follow the same path with `false → true`.
9. Confirm the selected ID and expanded-menu set did not change across either click.

A sidebar toggle is an event-to-state-to-UI round trip: the button asks the ViewModel to change a Boolean, LiveData notifies the active Activity, and the Activity resizes and rerenders from the current state.

Journey 3 is intentionally not covered here.
