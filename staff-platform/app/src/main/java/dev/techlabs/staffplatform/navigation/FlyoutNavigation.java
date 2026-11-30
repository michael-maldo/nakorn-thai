package dev.techlabs.staffplatform.navigation;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** Ephemeral flyout path, independent of the sidebar's persistent expanded menus. */
public final class FlyoutNavigation {
    private final Deque<NavigationItem> path = new ArrayDeque<>();

    public FlyoutNavigation(NavigationItem root) {
        if (!root.hasChildren()) throw new IllegalArgumentException("Root must have children");
        path.push(root);
    }

    public NavigationItem getCurrent() { return path.peek(); }
    public List<NavigationItem> getItems() { return getCurrent().getChildren(); }

    /** Returns a destination ID for a leaf, or null after entering a child menu. */
    public String choose(NavigationItem item) {
        if (!getItems().contains(item)) throw new IllegalArgumentException("Not in current menu");
        if (!item.hasChildren()) return item.getId();
        path.push(item);
        return null;
    }

    public boolean back() {
        if (path.size() == 1) return false;
        path.pop();
        return true;
    }
}
