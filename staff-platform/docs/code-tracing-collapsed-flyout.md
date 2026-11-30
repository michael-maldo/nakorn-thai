# Journey 5: Collapsed sidebar flyout interaction

Inspected on 5 November 2026. Source references use the current line numbers and may move after later edits.

Previous journey: [Navigation selection and Fragment replacement](code-tracing-fragment-navigation.md).
Next journey: [Activity recreation and ViewModel state retention](code-tracing-state-retention.md).

## Starting point

Keep the Activity visible and resumed, then collapse the sidebar with the hamburger.

The sidebar's rendering mode is false, its width is 72dp, and its rows show only top-level icons. A parent such as Orders still has children in its NavigationItem data even though the renderer has omitted those child rows.

There are two separate kinds of menu state:

| State | Owner | Lifetime |
|---|---|---|
| sidebarExpanded, expandedMenus, selectedNavigation | MainViewModel | Retained across Activity configuration recreation |
| Current flyout branch and its parent stack | FlyoutNavigation captured by popup callbacks | Temporary, for one open popup |

Opening and browsing a flyout does not add or remove IDs in expandedMenus.

## 1. Android dispatches a parent-icon click

**Framework event callback:** the row listener registered at [navigation/SidebarRenderer.java:44](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:44) runs on the main thread.

For a collapsed Orders row:

- item.hasChildren() is true.
- expanded is false.
- The listener takes the final branch and calls showFlyout() at [navigation/SidebarRenderer.java:50](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:50).

This is a synchronous Java call. It does not call MainActivity.onToggleMenu() or the ViewModel.

A collapsed leaf such as Dashboard takes the earlier onNavigate() branch instead; it needs no flyout.

## 2. Create a temporary navigation stack

At [navigation/SidebarRenderer.java:103](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:103), showFlyout() constructs:

```java
FlyoutNavigation navigation = new FlyoutNavigation(root);
```

The constructor at [navigation/FlyoutNavigation.java:11](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/FlyoutNavigation.java:11) rejects a root without children and pushes the parent onto an ArrayDeque.

For Orders:

```text
path, top first: [Orders]
getCurrent(): Orders
getItems(): Orders' children
```

getCurrent() at line 16 peeks without removing anything. getItems() at line 17 returns the current parent's child list.

This is ordinary Java collection logic. FlyoutNavigation is neither a ViewModel nor an Android lifecycle component.

## 3. Build the popup's Views

At renderer lines 104–114, Java constructs this View hierarchy:

```text
PopupWindow
└── content: vertical LinearLayout
    ├── back: Button
    └── scroll: ScrollView, weighted to use remaining height
        └── rows: vertical LinearLayout
```

The popup shell is built programmatically. Individual menu rows still reuse item_sidebar.xml through createRow().

The Back button is always present. Its text includes the current parent's title, using the navigation_back string at [strings.xml:8](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/res/values/strings.xml:8), for example "‹ Back · Orders".

## 4. Bound the popup to the visible app area

At [navigation/SidebarRenderer.java:117](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:117), getWindowVisibleDisplayFrame() fills a Rect with the visible display frame in screen coordinates.

The code calculates:

```text
margin = 8dp
width  = min(320dp, visible width minus two margins)
height = min(480dp, visible height minus two margins)
```

The actual expressions at renderer lines 119–120 also clamp each dimension to at least one pixel.

At [navigation/SidebarRenderer.java:121](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:121), the PopupWindow is constructed with those pixel dimensions and focusable=true. It also receives:

- A white background and elevation.
- Outside-touch dismissal.
- Clipping enabled.
- A ScrollView for entries that exceed the available height.

Position is calculated at [navigation/SidebarRenderer.java:175](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:175) using the anchor's screen location. The preferred x position is beside the anchor; both x and y are clamped into the visible frame.

At line 182, the root View's screen location is obtained. The subtraction at [navigation/SidebarRenderer.java:183](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:183) converts the chosen screen position into the window-relative coordinates passed to showAtLocation().

This is a popup near the icon, positioned with showAtLocation(); it is not a showAsDropDown() popup managed automatically by an anchor API.

The dimensions are calculated when opening. There is no resize listener in this component to recompute them continuously while an existing popup is open. Activity recreation closes the transient popup.

## 5. Render the current flyout level

The Runnable declared at [navigation/SidebarRenderer.java:127](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:127) renders a single current level. Calling its run() method is synchronous and does not create a thread.

The initial call is at renderer line 173. It:

1. Sets Back text using navigation.getCurrent().getTitle().
2. Removes any old child rows.
3. Iterates navigation.getItems().
4. Creates rows with expanded=true and depth=0 at line 133.
5. Adds a "›" suffix to labels for entries with children.
6. Installs a click listener on each row.
7. Resets the ScrollView position at line 149.

Passing expanded=true here means "show the row label and use expanded-mode styling." It does not change the sidebarExpanded LiveData value. Popup labels remain visible while the actual sidebar stays collapsed.

Each level uses depth=0 because deeper navigation replaces the displayed list rather than adding increasingly indented rows.

selectedId is the value captured when the flyout opened. Exact selection and ancestor styling use that value; it is not a separate LiveData subscription inside the popup. An external selection update rerenders the sidebar, which detaches the old anchor and dismisses the popup.

## 6. Click a child parent: drill into another level

**Framework event callback:** the popup row listener at [navigation/SidebarRenderer.java:138](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:138) runs.

At line 139 it synchronously calls navigation.choose(item).

In [navigation/FlyoutNavigation.java:20](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/FlyoutNavigation.java:20):

```java
if (!getItems().contains(item)) {
    throw new IllegalArgumentException("Not in current menu");
}
if (!item.hasChildren()) return item.getId();
path.push(item);
return null;
```

The membership check limits choices to the current parent's supplied children. It does not implement an authorization policy.

If the clicked item is a parent, choose() pushes it and returns null. The renderer interprets null as "drill down" and calls run() again at line 144.

No LiveData value is written and no Activity observer fires. Only the temporary stack and popup Views change.

For a hypothetical deeper tree:

```text
Before click: path = [Orders]
Click Fulfillment parent
After click:  path = [Fulfillment, Orders]
Visible list: Fulfillment's children
```

The production NavigationProvider currently has only one submenu level. This deeper example illustrates the implementation; it is not an existing production destination.

## 7. Back navigation and dismissal

The explicit Back button's listener is at [navigation/SidebarRenderer.java:152](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:152).

FlyoutNavigation.back() at [navigation/FlyoutNavigation.java:27](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/FlyoutNavigation.java:27) behaves as follows:

| Stack | Result | Popup action |
|---|---|---|
| More than one parent | Pop top and return true | Render the previous parent's children |
| Only root remains | Return false without popping | Dismiss popup |

Returning to a parent resets that level's scroll position to the top because run() calls scrollTo(0, 0).

The component also installs a KEYCODE_BACK listener on content at renderer line 157. If that View receives the event, ACTION_UP runs the same back-or-dismiss behavior. The popup requests focus at line 185.

Do not assume this listener intercepts every system gesture or focus configuration: PopupWindow and the focused child can also participate in Back dispatch. The explicit Back button is the direct navigation control implemented here.

Outside touches can dismiss the popup. These dismissal operations do not change selectedNavigation.

## 8. Click a leaf: dismiss, then publish selection

For a leaf, choose() returns its ID at [navigation/FlyoutNavigation.java:22](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/FlyoutNavigation.java:22) without pushing another parent.

The popup listener takes the non-null branch at [navigation/SidebarRenderer.java:140](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:140):

```java
popup.dismiss();
listener.onNavigate(destination);
```

The order matters: dismissal occurs before publishing the selected ID.

The existing MainActivity callback at [MainActivity.java:84](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:84) calls selectNavigation(). At [MainViewModel.java:38](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:38), setValue() writes selectedNavigation and synchronously notifies its active observer.

The observer at [MainActivity.java:139](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:139):

1. Logs the new ID.
2. Calls renderSidebar.run() at line 144.
3. Applies the existing Fragment routing rules.

Only selectedNavigation is written. Sidebar width remains collapsed, and expandedMenus retains its earlier contents.

For Pending, the ID is orders.pending. It has no mapped Fragment case, so the current Fragment remains displayed. This routing limitation was traced in Journey 4; opening a flyout does not add routes.

## 9. Recalculate the collapsed root highlight

During sidebar rendering, [navigation/SidebarRenderer.java:82](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:82) calls NavigationTree.isHighlighted().

At [navigation/NavigationTree.java:18](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationTree.java:18), an item is highlighted if:

```java
item.getId().equals(selectedId)
        || (!expanded && isAncestor(item, selectedId))
```

With expanded=false and selectedId="orders.pending", recursive traversal through Orders' children finds the match.

The Orders icon gets the selected background and white icon color even though the selected leaf is not a sidebar row. The traversal follows actual children, not String prefixes.

Reopening Orders' flyout shows Pending with exact selection styling because the newly opened popup captures the updated ID.

## 10. Cleanup follows anchor detachment

At [navigation/SidebarRenderer.java:167](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:167), an attach-state listener is registered on the sidebar row that opened the popup.

Its onViewDetachedFromWindow() callback at line 169 dismisses the popup. This can happen when:

- Sidebar rendering removes the previous row Views at renderer line 33.
- Activity recreation tears down the old View hierarchy.

The dismiss listener at line 172 removes the attach-state listener. The component does not place the PopupWindow, Activity Context, or View references inside MainViewModel.

A new opening constructs a new FlyoutNavigation at the root. The old drill-down stack is not restored.

## Execution and observer map

```mermaid
sequenceDiagram
    participant User
    participant Renderer as SidebarRenderer
    participant Path as FlyoutNavigation
    participant Popup as Popup Views
    participant Activity as MainActivity
    participant VM as MainViewModel

    User->>Renderer: Click collapsed parent icon
    Renderer->>Path: new FlyoutNavigation(root)
    Renderer->>Popup: Build, render current children, show
    User->>Popup: Click child
    Popup->>Path: choose(item)
    alt Item is a parent
        Path-->>Popup: null after push
        Popup->>Popup: Render new current level
    else Item is a leaf
        Path-->>Popup: destination ID
        Popup->>Popup: dismiss()
        Popup->>Activity: onNavigate(ID)
        Activity->>VM: selectNavigation(ID)
        VM->>Activity: Active LiveData observer notified synchronously
        Activity->>Renderer: Rerender collapsed ancestor highlight
    end
```

Opening, drilling down, and moving Back are synchronous UI operations following framework events. Only leaf selection publishes LiveData state in this path. None requires Activity recreation.

## Exact debugger breakpoints

Let launch finish and collapse the sidebar before starting this trace.

| Location | Inspect |
|---|---|
| [navigation/SidebarRenderer.java:50](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:50) | item ID, expanded=false, item.hasChildren()=true |
| [navigation/SidebarRenderer.java:103](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:103) | root, selectedId, anchor; Step Over constructs navigation |
| [navigation/FlyoutNavigation.java:13](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/FlyoutNavigation.java:13) | root and path before the first push |
| [navigation/SidebarRenderer.java:119](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:119) | visible Rect and margin; Step Over to inspect width |
| [navigation/SidebarRenderer.java:121](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:121) | width and height in pixels |
| [navigation/SidebarRenderer.java:129](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:129) | navigation.getCurrent().getTitle() |
| [navigation/SidebarRenderer.java:183](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:183) | x, y, windowLocation, visible; inspect calculated position |
| [navigation/SidebarRenderer.java:139](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:139) | Clicked item and current navigation parent |
| [navigation/FlyoutNavigation.java:21](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/FlyoutNavigation.java:21) | getItems(), item membership, item.hasChildren() |
| [navigation/FlyoutNavigation.java:23](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/FlyoutNavigation.java:23) | Parent path before push; requires a deeper test fixture |
| [navigation/SidebarRenderer.java:140](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:140) | destination: null for parent, ID for leaf |
| [navigation/FlyoutNavigation.java:28](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/FlyoutNavigation.java:28) | path.size() and root-level Back behavior |
| [navigation/SidebarRenderer.java:141](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:141) | Popup is still open before dismissal |
| [MainActivity.java:84](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainActivity.java:84) | navigationId after popup dismissal |
| [MainViewModel.java:38](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/MainViewModel.java:38) | New selection about to be published |
| [navigation/SidebarRenderer.java:84](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:84) | highlighted and ancestor; condition item.getId().equals("orders") |
| [navigation/SidebarRenderer.java:169](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/main/java/dev/techlabs/staffplatform/navigation/SidebarRenderer.java:169) | Anchor-detachment cleanup; Android framework callback |

A breakpoint stops before executing its line. Use Step Over for ordinary calls and Resume to reach a later event callback.

Useful read-only expressions in the flyout frame:

```java
navigation.getCurrent().getId()
navigation.getItems()
popup.isShowing()
anchor.isAttachedToWindow()
visible.width()
visible.height()
Thread.currentThread().getName()
```

Inspect private path directly in the FlyoutNavigation frame. Do not evaluate choose(), back(), or dismiss() just to inspect them: those methods change the state being traced.

## Exercises and existing test coverage

### Production-menu exercise

1. Expand Orders once, then collapse the sidebar. Remember the expanded-menu set.
2. Click Orders' icon and inspect popup sizing and its three child rows.
3. Use the explicit Back button at the root: the popup closes without selecting anything.
4. Open it again and select Pending.
5. Confirm selectedNavigation changes, the popup closes, and the sidebar stays collapsed.
6. Confirm Orders' icon is highlighted and expandedMenus is unchanged.
7. Reopen the popup and check Pending's exact highlight.

### Deeper-navigation debugger exercise

The existing test at [CollapsedNavigationTest.java:114](/home/gnostex/AndroidStudioProjects/StaffPlatform/app/src/androidTest/java/dev/techlabs/staffplatform/CollapsedNavigationTest.java:114) supplies a synthetic root → nested branch → leaf tree. Debug that individual test to observe choose() pushing a parent, Back popping it, deep leaf selection, and root highlighting.

The fixture is created at test lines 115–119. Interaction occurs at lines 133–138. The assertions at lines 139–156 check dismissal, selected ID, collapsed state, remembered menu IDs, and the rerendered root highlight.

This is test-only navigation data. No production definitions were changed and no tests were executed while preparing this documentation.
