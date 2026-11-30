Now that StaffPlatform is pushed to GitHub, we can begin v0.2.0 — Dynamic Navigation Foundation.

This is where we move from a working Android application shell toward a reusable, context-driven architecture.

I recommend doing this incrementally, with a working application after every change.

## 1. Create a development branch

Keep `main` as your stable v0.1.0 baseline.

```
cd ~/AndroidStudioProjects/StaffPlatform

git switch main
git pull --ff-only
git switch -c feature/dynamic-navigation
```

Verify:

```
git branch --show-current
```

Expected:

```
feature/dynamic-navigation
```

We won't modify the existing Fragment navigation yet.

## 2. Understand the architecture we're building

UserContext

Roles · Permissions · Operational context

NavigationProvider

Builds available menus from context

Left sidebar

Nested menus and destinations

Top bar

User actions and contextual menus

MainViewModel + FragmentManager

Selection state and feature display

The important distinction is that `NavigationProvider` will describe what navigation is available, while `MainActivity` will decide how to display it.

## 3. Our first coding exercise: hierarchical NavigationItem

Currently, your `NavigationItem` represents a single navigation entry.

We want to support this structure:

```
Dashboard
Orders
    Pending
    Preparing
    Completed
Settings
    General
    Printing
```

But we don't want to hardcode this hierarchy into `MainActivity`.

We'll begin by extending your existing `NavigationItem.java`.

For now, preserve its existing constructor and getters so `MainActivity` continues compiling.

Add the following field:

```
private final List<NavigationItem> children;
```

Then add an overloaded constructor:

```
public NavigationItem(
        String id,
        String title,
        int iconResId,
        List<NavigationItem> children) {

    this.id = id;
    this.title = title;
    this.iconResId = iconResId;
    this.children = children == null
            ? Collections.emptyList()
            : Collections.unmodifiableList(
                    new ArrayList<>(children));
}
```

Update the original constructor to delegate to the new one:

```
public NavigationItem(String id, String title, int iconResId) {
    this(id, title, iconResId, Collections.emptyList());
}
```

And add these methods:

```
public List<NavigationItem> getChildren() {
    return children;
}

public boolean hasChildren() {
    return !children.isEmpty();
}
```

You'll need these imports:

```
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
```

### What this gives us

You can now describe a menu tree using ordinary Java objects:

```
NavigationItem orders = new NavigationItem(
        "orders",
        "Orders",
        R.drawable.ic_orders,
        Arrays.asList(
                new NavigationItem("orders.pending", "Pending", 0),
                new NavigationItem("orders.preparing", "Preparing", 0),
                new NavigationItem("orders.completed", "Completed", 0)
        )
);
```

Here, `0` is a temporary placeholder meaning no icon resource is assigned to the submenu item. We'll handle icon-less items when implementing the renderer.

Notice that `Orders` contains other `NavigationItem` objects. This is a recursive data structure, and it lets us represent menus of arbitrary depth without inventing a separate Java class for every level.

The next step will be to create `NavigationProvider.java`, which generates the menu tree instead of defining it inside `MainActivity`.

## 4. Verify before continuing

After editing `NavigationItem.java`, run:

```
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Then launch the app. Dashboard, Orders, Settings, selection highlighting, and sidebar collapse should behave exactly as before.

Our objective for this first exercise is deliberately narrow: change the navigation data model without changing any existing UI behavior.

Once that's working, we'll introduce `NavigationProvider`, then nested-menu rendering, followed by simulated RBAC and dynamic top-bar navigation.


Excellent. Your `NavigationItem` now supports multiple levels of nesting, and both Gradle tasks pass.

The next milestone is to move navigation definitions out of `MainActivity` into a dedicated `NavigationProvider`.

We will not implement submenu rendering or RBAC yet. First, we'll separate the navigation configuration from the Android UI.

## Step 1 — Understand what we're changing

Currently, your `MainActivity` contains something like:

```
List<NavigationItem> navigationItems = Arrays.asList(
    new NavigationItem("dashboard", "Dashboard", R.drawable.ic_dashboard),
    new NavigationItem("orders", "Orders", R.drawable.ic_orders),
    new NavigationItem("settings", "Settings", R.drawable.ic_settings)
);
```

That works, but it means the Activity is responsible for defining the application's navigation.

We want this instead:

```
List<NavigationItem> navigationItems =
        NavigationProvider.getSidebarItems();
```

The Activity should render navigation, not decide what navigation exists.

## Step 2 — Create NavigationProvider.java

Inside your existing `navigation` package, create:

`app/src/main/java/dev/techlabs/staffplatform/navigation/NavigationProvider.java`

```
package dev.techlabs.staffplatform.navigation;

import java.util.Arrays;
import java.util.List;

import dev.techlabs.staffplatform.R;

public class NavigationProvider {

    public static List<NavigationItem> getSidebarItems() {

        return Arrays.asList(

                new NavigationItem(
                        "dashboard",
                        "Dashboard",
                        R.drawable.ic_dashboard
                ),

                new NavigationItem(
                        "orders",
                        "Orders",
                        R.drawable.ic_orders
                ),

                new NavigationItem(
                        "settings",
                        "Settings",
                        R.drawable.ic_settings
                )
        );
    }
}
```

Notice that we're returning exactly the same three items.

This is intentional: we are changing the architecture without changing application behavior.

## Step 3 — Modify MainActivity.java

Add this import:

```
import dev.techlabs.staffplatform.navigation.NavigationProvider;
```

Find your existing navigation definition:

```
List<NavigationItem> navigationItems = Arrays.asList(
    new NavigationItem("dashboard", "Dashboard", R.drawable.ic_dashboard),
    new NavigationItem("orders", "Orders", R.drawable.ic_orders),
    new NavigationItem("settings", "Settings", R.drawable.ic_settings)
);
```

Replace it with:

```
List<NavigationItem> navigationItems =
        NavigationProvider.getSidebarItems();
```

You can remove the unused `java.util.Arrays` import if Android Studio highlights it.

That's the only change needed in `MainActivity`.

## Step 4 — Test

Run:

```
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Then launch the application on your tablet and verify that Dashboard, Orders, Settings, sidebar expansion, selection highlighting, and rotation still work.

## Step 5 — Why this matters for RBAC

Eventually, we'll evolve:

```
NavigationProvider.getSidebarItems();
```

into something like:

```
NavigationProvider.getSidebarItems(userContext);
```

For example:

| Permission context | Available navigation                 |
| ------------------ | ------------------------------------ |
| Front of House     | Dashboard, Orders, Reservations      |
| Kitchen staff      | Dashboard, Kitchen Orders            |
| Manager            | Dashboard, Orders, Reports, Settings |
| Administrator      | All permitted application features   |

These are illustrative roles, not rules we're implementing yet.

The provider will eventually filter a hierarchical navigation tree according to permissions, including deeply nested submenus. We will use the same architectural approach for the top bar.

### One design decision to preserve

Although we're initially using a static method, `NavigationProvider` should eventually become an injectable service or repository-backed component. That will let it respond to login, logout, role changes, and changes in operational context without hardcoding those decisions into `MainActivity`.

For now, stop after Step 4. Once the refactor works, our next exercise will be to make `NavigationProvider` return a genuine multilevel tree, and then build a recursive sidebar renderer that can expand and collapse submenus.


---

## Let's proceed to the next milestone: v0.2.0 — Recursive Sidebar Navigation.

We now have two important pieces:

1. `NavigationItem` can contain children, grandchildren, and deeper levels.
2. `NavigationProvider` defines navigation separately from `MainActivity`.

Next, we'll make the sidebar display that hierarchy.

For this exercise, we'll implement expandable and collapsible submenus, while preserving the existing Dashboard, Orders, and Settings Fragment navigation.

## 1. What we're building

Target sidebar behavior

Click Orders or Settings to expand and collapse their submenus.

Our first implementation will focus on expanding the tree. The existing top-level destinations will remain available.

## 2. Update NavigationProvider

Open `NavigationProvider.java`.

Replace `getSidebarItems()` with:

```
public static List<NavigationItem> getSidebarItems() {

    return Arrays.asList(

        new NavigationItem(
            "dashboard",
            "Dashboard",
            R.drawable.ic_dashboard
        ),

        new NavigationItem(
            "orders",
            "Orders",
            R.drawable.ic_orders,
            Arrays.asList(
                new NavigationItem(
                    "orders.pending",
                    "Pending",
                    0
                ),
                new NavigationItem(
                    "orders.preparing",
                    "Preparing",
                    0
                ),
                new NavigationItem(
                    "orders.completed",
                    "Completed",
                    0
                )
            )
        ),

        new NavigationItem(
            "settings",
            "Settings",
            R.drawable.ic_settings,
            Arrays.asList(
                new NavigationItem(
                    "settings.general",
                    "General",
                    0
                ),
                new NavigationItem(
                    "settings.printing",
                    "Printing",
                    0
                )
            )
        )
    );
}
```

The submenu items use `0` because we haven't assigned icons to them.

## 3. Introduce expanded-menu state in MainViewModel

Your existing ViewModel already contains:

```
private final MutableLiveData<Boolean> sidebarExpanded;
private final MutableLiveData<String> selectedNavigation;
```

These are two different concepts.

- `sidebarExpanded` controls the width of the entire sidebar.
- `expandedMenus` will control which individual submenu groups are open.

Add these imports:

```
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
```

Then add this to `MainViewModel`:

```
private final MutableLiveData<Set<String>> expandedMenus =
        new MutableLiveData<>(Collections.emptySet());

public LiveData<Set<String>> getExpandedMenus() {
    return expandedMenus;
}

public void toggleMenu(String menuId) {

    Set<String> current = expandedMenus.getValue();

    Set<String> updated = new HashSet<>();

    if (current != null) {
        updated.addAll(current);
    }

    if (updated.contains(menuId)) {
        updated.remove(menuId);
    } else {
        updated.add(menuId);
    }

    expandedMenus.setValue(updated);
}
```

Notice that we create a new Set before updating LiveData. We don't modify the existing set in place.

This makes the state transition easier to reason about and test.

## 4. Create a recursive navigation renderer

To avoid making `MainActivity` increasingly complicated, create a new class:

`navigation/SidebarRenderer.java`

This class will create Android Views recursively.

```
package dev.techlabs.staffplatform.navigation;

import android.content.Context;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Set;

import dev.techlabs.staffplatform.R;

public class SidebarRenderer {

    public interface OnNavigationClick {
        void onNavigate(String navigationId);
        void onToggleMenu(String menuId);
    }

    public static void render(
            Context context,
            LinearLayout container,
            List<NavigationItem> items,
            Set<String> expandedMenus,
            String selectedId,
            boolean sidebarExpanded,
            OnNavigationClick listener) {

        container.removeAllViews();

        renderLevel(
                context,
                container,
                items,
                expandedMenus,
                selectedId,
                sidebarExpanded,
                listener,
                0
        );
    }

    private static void renderLevel(
            Context context,
            LinearLayout container,
            List<NavigationItem> items,
            Set<String> expandedMenus,
            String selectedId,
            boolean sidebarExpanded,
            OnNavigationClick listener,
            int depth) {

        for (NavigationItem item : items) {

            View itemView = View.inflate(
                    context,
                    R.layout.item_sidebar,
                    null
            );

            ImageView icon = itemView.findViewById(R.id.navIcon);
            TextView label = itemView.findViewById(R.id.navLabel);

            label.setText(item.getTitle());

            if (item.getIconResId() != 0) {
                icon.setImageResource(item.getIconResId());
                icon.setVisibility(View.VISIBLE);
            } else {
                icon.setVisibility(View.GONE);
            }

            label.setVisibility(
                    sidebarExpanded ? View.VISIBLE : View.GONE
            );

            int paddingLeft = dp(context, 12 + depth * 16);

            itemView.setPadding(
                    paddingLeft,
                    itemView.getPaddingTop(),
                    itemView.getPaddingRight(),
                    itemView.getPaddingBottom()
            );

            boolean selected = item.getId().equals(selectedId);

            itemView.setSelected(selected);

            if (selected) {
                itemView.setBackgroundResource(R.drawable.bg_nav_selected);
                label.setTextColor(android.graphics.Color.WHITE);
                icon.setColorFilter(android.graphics.Color.WHITE);
            } else {
                itemView.setBackgroundColor(android.graphics.Color.TRANSPARENT);
                label.setTextColor(android.graphics.Color.rgb(38, 50, 56));
                icon.setColorFilter(android.graphics.Color.rgb(38, 50, 56));
            }

            itemView.setContentDescription(item.getTitle());

            itemView.setOnClickListener(v -> {

                if (item.hasChildren()) {
                    listener.onToggleMenu(item.getId());
                } else {
                    listener.onNavigate(item.getId());
                }
            });

            container.addView(itemView);

            if (item.hasChildren()
                    && expandedMenus.contains(item.getId())
                    && sidebarExpanded) {

                renderLevel(
                        context,
                        container,
                        item.getChildren(),
                        expandedMenus,
                        selectedId,
                        sidebarExpanded,
                        listener,
                        depth + 1
                );
            }
        }
    }

    private static int dp(Context context, int value) {
        return (int) (
                value * context.getResources()
                        .getDisplayMetrics().density
        );
    }
}
```

### What makes this recursive?

This is the important part:

```
renderLevel(
    context,
    container,
    item.getChildren(),
    expandedMenus,
    selectedId,
    sidebarExpanded,
    listener,
    depth + 1
);
```

`renderLevel()` calls itself with the children of the current item.

Every recursive call increases `depth` by one.

That depth determines the indentation.

There is no hardcoded maximum nesting depth in this algorithm, although practical navigation should have a reasonable depth.

## 5. Connect SidebarRenderer to MainActivity

This is where we need to change the existing implementation carefully.

Currently, `MainActivity` directly creates the sidebar entries using a `for` loop and separately updates their labels and selection styling.

We should replace that rendering logic rather than keep both systems running.

Add:

```
import dev.techlabs.staffplatform.navigation.SidebarRenderer;
```

After obtaining `navigationContainer`, create a callback:

```
SidebarRenderer.OnNavigationClick navigationClick =
        new SidebarRenderer.OnNavigationClick() {

            @Override
            public void onNavigate(String navigationId) {
                viewModel.selectNavigation(navigationId);
            }

            @Override
            public void onToggleMenu(String menuId) {
                viewModel.toggleMenu(menuId);
            }
        };
```

Then create a single rendering operation:

```
Runnable renderSidebar = () -> {

    Boolean expanded = viewModel.getSidebarExpanded().getValue();

    Set<String> expandedMenus =
            viewModel.getExpandedMenus().getValue();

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
```

Add imports:

```
import java.util.Collections;
import java.util.Set;
```

Now subscribe to changes:

```
viewModel.getExpandedMenus().observe(this, value -> {
    renderSidebar.run();
});
```

Call `renderSidebar.run()` at the end of your existing `sidebarExpanded` observer, after updating the sidebar width.

Also call it at the end of your existing `selectedNavigation` observer, after the Fragment navigation logic.

### Important cleanup

Remove the original loop that manually inflates and adds `item_sidebar` views.

Remove the old loops that update each navigation label's visibility and selection styling, because `SidebarRenderer` now handles those responsibilities.

Keep your existing hamburger click handler, sidebar width adjustment, and FragmentManager logic.

A limitation in this first exercise: a parent with children now expands instead of navigating. Dashboard remains a destination, while Orders and Settings become expandable groups. Their existing Fragments still exist, but selecting a submenu ID such as `orders.pending` won't yet display the Orders Fragment because the current Fragment switch only recognizes `"orders"`. We'll introduce explicit destination mapping in the next step rather than silently mapping every child to its parent.

## 6. Compile and test

```
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Then verify on your tablet:

- Dashboard still opens its Fragment.
- Orders expands to show Pending, Preparing, Completed.
- Settings expands to show General and Printing.
- Clicking Orders again collapses its submenu.
- Both Orders and Settings can remain expanded independently.
- Rotating the tablet preserves expanded-menu state through the ViewModel.
- Collapsing the entire sidebar hides nested entries without losing which groups were expanded.

One implementation detail: this first renderer rebuilds the sidebar whenever relevant state changes. That's acceptable for our small learning exercise; later we can optimize it and preserve keyboard focus and accessibility behavior.

Once this works, we'll address destination routing for nested items, followed by permission-based tree filtering and dynamic top-bar navigation.