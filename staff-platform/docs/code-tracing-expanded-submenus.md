# Journey 3: Expanded sidebar submenu interaction

Inspected against the current Java implementation on 3 November 2026. Line references describe that snapshot and may move after future edits.

Previous journeys: [Application launch](code-tracing-launch.md) and [Sidebar expansion/collapse](code-tracing-sidebar-toggle.md).

This journey follows opening and closing a parent menu in the expanded sidebar, then selecting one of its leaves. It stops at the existing routing boundary; the detailed Fragment-replacement journey remains Journey 4.

## 1. Starting state and navigation definitions

Start with the Activity resumed, the screen awake and unlocked, and the sidebar expanded:

| State | Fresh-launch value |
|---|---|
| sidebarExpanded | true |
| expandedMenus | Empty set |
| selectedNavigation | dashboard |
| Sidebar width | 220dp |

The definition at [navigation/NavigationProvider.java:21](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationProvider.java:21) makes Orders a parent with three children:

```text
Orders                    id = orders
├── Pending               id = orders.pending
├── Preparing             id = orders.preparing
└── Completed             id = orders.completed
```

Settings is another parent, defined at provider line 44. Dashboard has no children.

These relationships come from the child lists, not the punctuation in the IDs. The IDs could be unrelated strings and menu expansion would still work.

[NavigationItem.java:51](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationItem.java:51) implements hasChildren() by testing whether its children list is empty.

## 2. A rendered row already owns a click listener

During rendering, [navigation/SidebarRenderer.java:43](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:43) creates each visible row and line 44 registers its click listener:

```java
row.setOnClickListener(v -> {
    if (!item.hasChildren()) {
        listener.onNavigate(item.getId());
    } else if (expanded) {
        listener.onToggleMenu(item.getId());
    } else {
        showFlyout(context, row, item, selectedId, listener);
    }
});
```

The lambda captures the particular NavigationItem for that row, the rendering-mode Boolean, and the callback supplied by MainActivity.

The View parameter v is the clicked row. The code gets the navigation ID from the captured item, rather than from a row index.

This matters because expanded children add more Views to the same container. There is no one-to-one correspondence between rendered row positions and top-level navigation-item positions.

Registering the listener does not execute it. Android invokes it later in response to a click.

## 3. Click Orders: Android dispatches an event

**Entry point: framework event callback.**

Click the Orders row while the sidebar is expanded. Android invokes the listener on the main/UI thread.

At renderer line 45:

- item.getId() is "orders".
- item.hasChildren() is true.
- expanded is true.

The leaf branch is skipped. At [navigation/SidebarRenderer.java:48](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:48), the renderer calls:

```java
listener.onToggleMenu(item.getId());
```

This is now an ordinary synchronous Java interface-method call. The implementation supplied by MainActivity is at [MainActivity.java:88](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:88):

```java
public void onToggleMenu(String menuId) {
    viewModel.toggleMenu(menuId);
}
```

The renderer reports an interaction through an interface. It does not directly depend on MainViewModel.

**Opening Orders does not select "orders".** Parents take the toggle branch; only leaves take the navigation branch. The currently displayed Fragment therefore stays as it was.

## 4. MainViewModel copies and toggles the menu-ID set

**Synchronous Java call:** [MainViewModel.java:45](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:45).

The method reads the existing set at line 47, creates a new HashSet at line 49, and copies the previous entries at line 52.

It then toggles only the clicked menu ID:

```java
if (updated.contains(menuId)) {
    updated.remove(menuId);
} else {
    updated.add(menuId);
}

expandedMenus.setValue(updated);
```

The contains check is at [MainViewModel.java:55](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:55); notification begins at [MainViewModel.java:61](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:61).

For the first Orders click:

```text
menuId = "orders"
current = []
updated before toggle = []
updated after toggle = ["orders"]
```

For the next Orders click:

```text
menuId = "orders"
current = ["orders"]
updated after toggle = []
```

The code copies the set rather than modifying the previously stored set in place. setValue() explicitly publishes the new state to LiveData observers. Mutating a collection alone would not automatically tell LiveData that its contents changed.

The new HashSet is not wrapped as unmodifiable by this method; copying it does not make it immutable.

Sidebar width state and selected navigation are not written by toggleMenu().

## 5. LiveData notifies the expanded-menu observer

**LiveData notification:** the observer registered at [MainActivity.java:113](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:113) runs with the new set as its value parameter.

```java
viewModel.getExpandedMenus().observe(this, value -> {
    renderSidebar.run();
});
```

Here, this is the Activity's LifecycleOwner. Since the Activity is resumed, the observer is active.

With setValue() called on the main thread, this notification is synchronous: the observer normally runs before toggleMenu() returns. There is no background worker or postValue() in this path.

The lambda's value parameter contains the notification value, but its body does not use that parameter directly. Instead, renderSidebar reads all current state through the ViewModel at [MainActivity.java:95](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:95):

- sidebarExpanded remains true.
- expandedMenus now contains "orders".
- selectedNavigation remains "dashboard".

Calling Runnable.run() executes its body on the current thread. It does not start a thread.

The other LiveData observers are not notified simply because their values were read. Neither the sidebar-width observer nor the selected-navigation observer is triggered by this parent-menu toggle.

## 6. Recursive rendering adds Orders' child rows

At [navigation/SidebarRenderer.java:33](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:33), render() removes the previous navigation Views. It calls renderLevel() again with depth 0.

For Orders, the condition at [navigation/SidebarRenderer.java:54](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:54) now succeeds:

```java
expanded && item.hasChildren() && expandedMenus.contains(item.getId())
```

The renderer recursively calls itself at line 55, passing:

```text
items = Orders' children
expandedMenus = ["orders"]
selectedId = "dashboard"
expanded = true
depth = 1
```

The same LinearLayout container is passed to every recursion level. The result is a flat sequence of row Views representing a tree:

```text
navigationContainer
├── Dashboard row     depth 0
├── Orders row        depth 0
├── Pending row       depth 1
├── Preparing row     depth 1
├── Completed row     depth 1
└── Settings row      depth 0
```

At [navigation/SidebarRenderer.java:79](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:79), indentation is computed from depth:

```java
dp(context, 12 + depth * 16)
```

This gives start padding of 12dp at depth 0, 28dp at depth 1, and 44dp at depth 2. Labels stay visible because expanded is true at renderer line 68. Current submenu definitions use icon resource 0; their icon Views are hidden in expanded mode at line 74.

Rows are created by inflating [item_sidebar.xml](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/layout/item_sidebar.xml). The recursive data structure does not require a nested ViewGroup for every menu.

After the observer returns, the synchronous call stack unwinds. Android performs measurement, layout, and drawing as needed after the View changes.

## 7. Multiple open menus and deeper trees

Clicking Settings while Orders is open produces a set containing both IDs:

```text
expandedMenus = ["orders", "settings"]
```

HashSet iteration order is unspecified; the printed order is not meaningful. Visual row order comes from the navigation lists, not the set.

There is no accordion rule that automatically closes Orders when Settings opens.

The recursive renderer supports additional nesting. For illustration only, imagine a future child parent:

```text
Orders
└── Fulfillment          parent
    └── Packing          leaf
```

This is not in the current NavigationProvider and was not added for this guide.

To display Packing in expanded mode, the renderer must encounter both open ancestors. The set would need to include Orders' ID and Fulfillment's ID.

Closing Orders removes only Orders' ID. It does not recursively delete remembered IDs for child parents. Reopening Orders can therefore restore previously open nested branches.

The provider currently defines only one submenu level, so deeper behavior is explained from the recursive implementation rather than presented as an available production menu.

## 8. Click Pending: selection follows a different path

Once Orders is open, click Pending.

At [navigation/SidebarRenderer.java:45](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:45), item.hasChildren() is false, so the renderer calls onNavigate() at line 46 instead of onToggleMenu().

The callback at [MainActivity.java:83](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:83) invokes selectNavigation(). At [MainViewModel.java:38](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:38):

```java
selectedNavigation.setValue(navigationId);
```

The active selected-navigation observer registered at [MainActivity.java:139](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:139) is notified synchronously and rerenders the sidebar at line 144.

The resulting state is:

| State | Value after selecting Pending |
|---|---|
| sidebarExpanded | true |
| expandedMenus | Contains orders |
| selectedNavigation | orders.pending |

The menu stays open: leaf selection does not remove its parent from expandedMenus.

### Selection styling

At [navigation/SidebarRenderer.java:82](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:82), isHighlighted() is evaluated using expanded=true. The equality check at [navigation/NavigationTree.java:18](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationTree.java:18) highlights Pending as the exact selection.

The separate ancestor traversal at [navigation/NavigationTree.java:7](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationTree.java:7) finds that Orders contains Pending. Renderer line 85 marks the Orders row activated, and line 92 gives it the pale ancestor background.

Thus Pending has the solid selection background, while Orders has visually distinct ancestor styling.

Android's View.setSelected() is just a View property here. It does not write selectedNavigation back into the ViewModel. The renderer is applying the state it received.

### Current routing boundary

After rendering, the selected-navigation observer examines the ID. The switch at [MainActivity.java:152](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:152) maps only dashboard, orders, and settings.

"orders.pending" reaches the default case at [MainActivity.java:175](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:175) and returns without scheduling a Fragment replacement. On the fresh-launch exercise, Dashboard therefore remains displayed even though Pending becomes selected.

This is the current, explicit implementation boundary. Opening a parent menu also does not route to that parent's Fragment. Journey 4 will trace existing Fragment mappings and replacement separately.

## 9. Close Orders while Pending remains selected

Click Orders again.

- toggleMenu("orders") removes "orders" from the set.
- The expanded-menu observer rerenders.
- Orders' child rows are not recreated.
- selectedNavigation remains "orders.pending".
- Orders keeps its pale ancestor indication, even though the exact selected row is currently hidden.
- The current main Fragment remains unchanged by this toggle.

Reopening Orders recreates Pending and restores its exact selection styling from the retained ID.

This is the distinction between a branch's open/closed state and the navigation selection.

## Execution map

```text
Parent click — framework event callback, main thread
  → SidebarRenderer row lambda
    → OnNavigationClick.onToggleMenu() — synchronous Java
      → MainViewModel.toggleMenu() — synchronous Java
        → expandedMenus.setValue()
          → expanded-menu observer — synchronous LiveData notification
            → renderSidebar.run()
              → SidebarRenderer.render()
                → renderLevel()
                  → recursively add open children
        ← observer returns before setValue() returns

Leaf click — framework event callback, main thread
  → SidebarRenderer row lambda
    → OnNavigationClick.onNavigate() — synchronous Java
      → MainViewModel.selectNavigation()
        → selectedNavigation.setValue()
          → selected-navigation observer — synchronous LiveData notification
            → rerender highlighting
            → check existing destination mapping
```

Neither ordinary interaction requires Activity recreation or calls onCreate() again. These are event callbacks and state notifications, not new lifecycle launches.

## State and observer checklist

| Interaction | State written | Observer notified | UI result |
|---|---|---|---|
| Open parent | expandedMenus | Expanded-menu observer | Children added |
| Close parent | expandedMenus | Expanded-menu observer | Children removed |
| Select leaf | selectedNavigation | Selected-navigation observer | Exact and ancestor styling recalculated |
| Any of the above in this journey | sidebarExpanded is retained | Sidebar-width observer is not notified by these operations | Sidebar stays expanded |

## Exact debugger breakpoints

Wait until startup finishes before performing clicks. Rendering breakpoints also fire during initial observer delivery.

| Location | What to inspect |
|---|---|
| [navigation/SidebarRenderer.java:45](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:45) | item.getId(), item.hasChildren(), expanded; compare Orders with Pending |
| [navigation/SidebarRenderer.java:48](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:48) | Parent branch: menu ID about to be sent to listener |
| [MainActivity.java:89](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:89) | menuId and ViewModel state before toggleMenu() |
| [MainViewModel.java:49](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:49) | current set; Step Over to create updated |
| [MainViewModel.java:55](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:55) | menuId, current, updated, updated.contains(menuId) |
| [MainViewModel.java:61](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:61) | New set about to be published; Step Over runs active observers |
| [MainActivity.java:114](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:114) | Observer parameter value; inspect the call stack back to setValue() |
| [MainActivity.java:100](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:100) | expanded and expandedMenus; evaluate selected ID through viewModel |
| [navigation/SidebarRenderer.java:54](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:54) | item ID, depth, expandedMenus membership; watch Orders pass the condition |
| [navigation/SidebarRenderer.java:43](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:43) | Conditional breakpoint depth == 1 to observe child-row creation |
| [navigation/SidebarRenderer.java:79](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:79) | depth and computed start-padding expression |
| [navigation/SidebarRenderer.java:46](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:46) | Leaf branch: item.getId() should be orders.pending |
| [MainViewModel.java:38](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:38) | navigationId before selectedNavigation changes |
| [MainActivity.java:141](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:141) | selectedId after leaf selection |
| [navigation/SidebarRenderer.java:84](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:84) | highlighted and ancestor; conditional breakpoint item.getId().equals("orders") or item.getId().equals("orders.pending") |
| [MainActivity.java:177](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:177) | Existing unmapped-submenu log; confirm no Fragment commit follows |

A breakpoint stops before executing that line. For example, at ViewModel line 61 the new set has been built but not yet published. After stepping over setValue(), the active observer's rendering has already run.

Use frame-appropriate debugger expressions:

```java
// Renderer frame
item.getId()
item.hasChildren()
expandedMenus.contains(item.getId())
depth
container.getChildCount()

// ViewModel toggleMenu frame
menuId
current
updated
selectedNavigation.getValue()
sidebarExpanded.getValue()

// MainActivity renderSidebar frame
viewModel.getExpandedMenus().getValue()
viewModel.getSelectedNavigation().getValue()
viewModel.getSidebarExpanded().getValue()
```

Avoid evaluating toggleMenu(), selectNavigation(), or renderSidebar.run() just to inspect them; those calls mutate state or rebuild Views.

## Hands-on tracing exercise

1. Start the app in Debug, wait for startup, and keep the sidebar expanded.
2. Click Orders. Follow "orders" through onToggleMenu(), toggleMenu(), setValue(), and the expanded-menu observer.
3. Confirm three child rows are added at depth 1 and selection remains dashboard.
4. Click Settings. Confirm both menu IDs are retained; Settings does not close Orders.
5. Click Pending. Follow onNavigate() into selectedNavigation.setValue().
6. Confirm Pending's exact highlight and Orders' pale ancestor background.
7. Confirm the existing unmapped-submenu branch logs orders.pending and leaves the current Fragment in place.
8. Close Orders. Confirm Pending's row disappears but its selected ID remains.
9. Reopen Orders. Confirm Pending's selected styling returns from state.
10. Inspect the main thread's call stack during an observer notification to distinguish framework click dispatch from your synchronous calls.

Only this documentation file was created for Journey 3. Source code, tests, configuration, and Git history were not changed. Journey 4 remains pending.
