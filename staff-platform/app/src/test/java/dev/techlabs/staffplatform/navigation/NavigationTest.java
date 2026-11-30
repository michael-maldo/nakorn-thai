package dev.techlabs.staffplatform.navigation;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class NavigationTest {
    private final NavigationItem leaf = new NavigationItem("unrelated-id", "Leaf", 0);
    private final NavigationItem middle = new NavigationItem("middle", "Middle", 0,
            Collections.singletonList(leaf));
    private final NavigationItem root = new NavigationItem("root", "Root", 0,
            Collections.singletonList(middle));

    @Test public void ancestorsFollowTreeInsteadOfIdPrefixes() {
        assertTrue(NavigationTree.isAncestor(root, leaf.getId()));
        assertTrue(NavigationTree.isAncestor(middle, leaf.getId()));
        assertFalse(NavigationTree.isAncestor(root, root.getId()));
        assertFalse(NavigationTree.isAncestor(root, "root.fake"));
        assertFalse(NavigationTree.isAncestor(root, null));
        assertFalse(NavigationTree.isAncestor(leaf, leaf.getId()));
    }

    @Test public void collapsedHighlightsOnlyContainingRoot() {
        NavigationItem other = new NavigationItem("other", "Other", 0,
                Collections.singletonList(new NavigationItem("root.fake", "Other leaf", 0)));
        assertTrue(NavigationTree.isHighlighted(root, leaf.getId(), false));
        assertFalse(NavigationTree.isHighlighted(other, leaf.getId(), false));
        assertFalse(NavigationTree.isHighlighted(root, leaf.getId(), true));
        assertTrue(NavigationTree.isHighlighted(leaf, leaf.getId(), true));
        assertTrue(NavigationTree.isHighlighted(root, root.getId(), false));
    }

    @Test public void deepSelectionAndBackDoNotAlterDefinition() {
        FlyoutNavigation flyout = new FlyoutNavigation(root);
        assertNull(flyout.choose(middle));
        assertSame(middle, flyout.getCurrent());
        assertEquals(leaf.getId(), flyout.choose(leaf));
        assertTrue(flyout.back());
        assertSame(root, flyout.getCurrent());
        assertFalse(flyout.back());
        assertEquals(Collections.singletonList(middle), root.getChildren());
    }

    @Test public void supportsManyLevelsAndSiblingBranches() {
        NavigationItem tree = leaf;
        for (int i = 0; i < 30; i++) {
            tree = new NavigationItem("level" + i, "Level", 0,
                    Arrays.asList(new NavigationItem("sibling" + i, "Sibling", 0), tree));
        }
        assertTrue(NavigationTree.isAncestor(tree, leaf.getId()));
        FlyoutNavigation flyout = new FlyoutNavigation(tree);
        for (int i = 0; i < 29; i++) assertNull(flyout.choose(flyout.getItems().get(1)));
        assertEquals(leaf.getId(), flyout.choose(flyout.getItems().get(1)));
        for (int i = 0; i < 29; i++) assertTrue(flyout.back());
        assertFalse(flyout.back());
    }

    @Test(expected = IllegalArgumentException.class)
    public void cannotSelectOutsideCurrentFilteredBranch() {
        new FlyoutNavigation(root).choose(new NavigationItem("hidden", "Hidden", 0));
    }

    @Test public void existingProviderDestinationsRemainReachable() {
        java.util.List<NavigationItem> items = NavigationProvider.getSidebarItems();
        NavigationItem dashboard = items.stream().filter(item -> item.getId().equals("dashboard"))
                .findFirst().orElseThrow(AssertionError::new);
        NavigationItem orders = items.stream().filter(item -> item.getId().equals("orders"))
                .findFirst().orElseThrow(AssertionError::new);
        NavigationItem settings = items.stream().filter(item -> item.getId().equals("settings"))
                .findFirst().orElseThrow(AssertionError::new);
        assertFalse(dashboard.hasChildren());
        assertFalse(orders.hasChildren());
        FlyoutNavigation flyout = new FlyoutNavigation(settings);
        assertEquals("settings.businessSettings", flyout.choose(flyout.getItems().get(0)));
        assertTrue(NavigationTree.isHighlighted(settings, "settings.businessSettings", false));
        assertFalse(NavigationTree.isHighlighted(orders, "settings.businessSettings", false));
    }
}
