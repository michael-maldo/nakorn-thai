package dev.techlabs.staffplatform.features.googlereviews;

import dev.techlabs.staffplatform.navigation.NavigationItem;
import dev.techlabs.staffplatform.navigation.NavigationProvider;
import dev.techlabs.staffplatform.navigation.NavigationTree;
import org.junit.Test;
import static org.junit.Assert.*;

public class GoogleReviewsRepositoryTest {
    @Test public void postsOnlyProviderOrderAndOpaqueCursor() {
        var initial = GoogleReviewsRepository.pageRequest(0, null);
        assertEquals("RECENT", initial.get("order").getAsString());
        assertFalse(initial.has("cursor"));
        var next = GoogleReviewsRepository.pageRequest(1, "opaque+/=:");
        assertEquals("HIGHEST", next.get("order").getAsString());
        assertEquals("opaque+/=:", next.get("cursor").getAsString());
        assertEquals(2, next.size());
        assertEquals("LOWEST", GoogleReviewsRepository.pageRequest(2, null).get("order").getAsString());
    }

    @Test public void googleReviewsIsASiblingOfExistingRestaurantDestinations() {
        NavigationItem settings = NavigationProvider.getSidebarItems().stream()
                .filter(item -> item.getId().equals("settings")).findFirst().get();
        NavigationItem restaurant = settings.getChildren().stream()
                .filter(item -> item.getId().equals("settings.restaurants")).findFirst().get();
        assertEquals("Restaurant Settings", restaurant.getTitle());
        assertFalse(restaurant.hasChildren());
        assertTrue(settings.getChildren().stream().anyMatch(item -> item.getId().equals("settings.restaurantMenu")
                && item.getTitle().equals("Restaurant Menu")));
        assertEquals(1L, settings.getChildren().stream().filter(item -> item.getId().equals("settings.googleReviews")).count());
        assertTrue(NavigationTree.isHighlighted(settings, "settings.googleReviews", false));
    }
}
