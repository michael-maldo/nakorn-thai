package dev.techlabs.staffplatform.navigation;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Set;
import dev.techlabs.staffplatform.R;

public class SidebarRenderer {
    public interface OnNavigationClick {
        void onNavigate(String navigationId);
        void onToggleMenu(String menuId);
    }

    public static void render(Context context,
                              LinearLayout container,
                              List<NavigationItem> items,
                              Set<String> expandedMenus,
                              String selectedId,
                              boolean sidebarExpanded,
                              OnNavigationClick listener) {
        // Removing the old anchor also dismisses any transient flyout.
        container.removeAllViews();
        renderLevel(context, container, items, expandedMenus, selectedId,
                sidebarExpanded, listener, 0);
    }

    private static void renderLevel(Context context, LinearLayout container,
                                    List<NavigationItem> items, Set<String> expandedMenus,
                                    String selectedId, boolean expanded,
                                    OnNavigationClick listener, int depth) {
        for (NavigationItem item : items) {
            boolean childrenVisible = expanded && item.hasChildren()
                    && expandedMenus.contains(item.getId());
            View row = createRow(context, container, item, selectedId, expanded,
                    depth, childrenVisible);
            row.setOnClickListener(v -> {
                if (!item.hasChildren()) {
                    listener.onNavigate(item.getId());
                } else if (expanded) {
                    listener.onToggleMenu(item.getId());
                } else {
                    showFlyout(context, row, item, selectedId, listener);
                }
            });
            container.addView(row);
            if (childrenVisible) {
                renderLevel(context, container, item.getChildren(), expandedMenus,
                        selectedId, true, listener, depth + 1);
            }
        }
    }

    private static View createRow(Context context, LinearLayout container,
                                   NavigationItem item, String selectedId,
                                   boolean expanded, int depth, boolean childrenVisible) {
        View row = LayoutInflater.from(context).inflate(R.layout.item_sidebar, container, false);
        ImageView icon = row.findViewById(R.id.navIcon);
        TextView label = row.findViewById(R.id.navLabel);
        ImageView chevron = row.findViewById(R.id.navChevron);
        chevron.setOnClickListener(v -> row.performClick());
        // Match the decision used to render children; keep the narrow rail icon-only.
        chevron.setVisibility(expanded && item.hasChildren() ? View.VISIBLE : View.GONE);
        if (item.hasChildren()) {
            chevron.setImageResource(childrenVisible
                    ? R.drawable.ic_expand_more : R.drawable.ic_chevron_right);
        }
        label.setText(item.getTitle());
        label.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (item.getIconResId() != 0) {
            icon.setImageResource(item.getIconResId());
        } else {
            // Keep icon-only navigation reachable even for a dynamically supplied iconless root.
            icon.setImageResource(android.R.drawable.ic_menu_more);
            icon.setVisibility(expanded ? View.GONE : View.VISIBLE);
        }
        label.setSingleLine(false);
        row.setMinimumHeight(dp(context, 60));
        row.getLayoutParams().height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
        // Floor rail padding so density rounding cannot clip the 24dp icon
        // inside the 72dp sidebar after the outer 12dp padding on each side.
        int railPadding = (int) (12 * context.getResources().getDisplayMetrics().density);
        row.setPaddingRelative(expanded ? dp(context, 12 + depth * 16) : railPadding,
                dp(context, 12), expanded ? dp(context, 12) : railPadding, dp(context, 12));

        boolean highlighted = NavigationTree.isHighlighted(item, selectedId, expanded);
        boolean ancestor = NavigationTree.isAncestor(item, selectedId);
        row.setSelected(highlighted);
        row.setActivated(ancestor);
        int foreground = Color.rgb(38, 50, 56);
        if (highlighted) {
            row.setBackgroundResource(R.drawable.bg_nav_selected);
            foreground = Color.WHITE;
        } else if (ancestor) {
            // Ancestors have a pale background; exact selections retain the solid background.
            row.setBackgroundColor(Color.rgb(207, 230, 240));
        }
        label.setTextColor(foreground);
        icon.setColorFilter(foreground);
        chevron.setColorFilter(foreground);
        row.setContentDescription(item.getTitle());
        row.setTooltipText(item.getTitle());
        return row;
    }

    private static void showFlyout(Context context, View anchor, NavigationItem root,
                                   String selectedId, OnNavigationClick listener) {
        FlyoutNavigation navigation = new FlyoutNavigation(root);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8));
        Button back = new Button(context);
        content.addView(back);
        ScrollView scroll = new ScrollView(context);
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        content.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        Rect visible = new Rect();
        anchor.getWindowVisibleDisplayFrame(visible);
        int margin = dp(context, 8);
        int width = Math.min(dp(context, 320), Math.max(1, visible.width() - 2 * margin));
        int height = Math.min(dp(context, 480), Math.max(1, visible.height() - 2 * margin));
        PopupWindow popup = new PopupWindow(content, width, height, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.WHITE));
        popup.setElevation(dp(context, 12));
        popup.setOutsideTouchable(true);
        popup.setClippingEnabled(true);

        Runnable render = new Runnable() {
            @Override public void run() {
                back.setText(context.getString(R.string.navigation_back,
                        navigation.getCurrent().getTitle()));
                rows.removeAllViews();
                for (NavigationItem item : navigation.getItems()) {
                    // Flyout parents drill into another level; their children
                    // are not displayed inline beside the current rows.
                    View row = createRow(context, rows, item, selectedId, true, 0, false);
                    row.setOnClickListener(v -> {
                        String destination = navigation.choose(item);
                        if (destination != null) {
                            popup.dismiss();
                            listener.onNavigate(destination);
                        } else {
                            run();
                        }
                    });
                    rows.addView(row);
                }
                scroll.scrollTo(0, 0);
            }
        };
        back.setOnClickListener(v -> {
            if (navigation.back()) render.run();
            else popup.dismiss();
        });
        content.setFocusableInTouchMode(true);
        content.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    if (navigation.back()) render.run();
                    else popup.dismiss();
                }
                return true;
            }
            return false;
        });
        View.OnAttachStateChangeListener attachment = new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { popup.dismiss(); }
        };
        anchor.addOnAttachStateChangeListener(attachment);
        popup.setOnDismissListener(() -> anchor.removeOnAttachStateChangeListener(attachment));
        render.run();
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        int x = Math.max(visible.left + margin,
                Math.min(location[0] + anchor.getWidth(), visible.right - width - margin));
        int y = Math.max(visible.top + margin,
                Math.min(location[1], visible.bottom - height - margin));
        // showAtLocation coordinates are relative to the application window.
        int[] windowLocation = new int[2];
        anchor.getRootView().getLocationOnScreen(windowLocation);
        popup.showAtLocation(anchor, Gravity.TOP | Gravity.LEFT,
                x - windowLocation[0], y - windowLocation[1]);
        content.requestFocus();
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
