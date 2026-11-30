package dev.techlabs.staffplatform.navigation;

/** Tree relationships use IDs only for equality, never naming conventions. */
public final class NavigationTree {
    private NavigationTree() {}

    public static boolean isAncestor(NavigationItem item, String selectedId) {
        for (NavigationItem child : item.getChildren()) {
            if (child.getId().equals(selectedId) || isAncestor(child, selectedId)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isHighlighted(NavigationItem item, String selectedId,
                                        boolean expanded) {
        return item.getId().equals(selectedId)
                || (!expanded && isAncestor(item, selectedId));
    }
}
