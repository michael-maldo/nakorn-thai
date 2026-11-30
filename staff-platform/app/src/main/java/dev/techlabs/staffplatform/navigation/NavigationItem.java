package dev.techlabs.staffplatform.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class NavigationItem {

    private final String id;
    private final String title;
    private final int iconResId;
    private final List<NavigationItem> children;

    public NavigationItem(String id, String title, int iconResId) {
//        this.id = id;
//        this.title = title;
//        this.iconResId = iconResId;
        this(id, title, iconResId, Collections.emptyList());
    }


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

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public int getIconResId() {
        return iconResId;
    }

    public List<NavigationItem> getChildren() { return children; }

    public boolean hasChildren() {
        return !children.isEmpty();
    }
}
