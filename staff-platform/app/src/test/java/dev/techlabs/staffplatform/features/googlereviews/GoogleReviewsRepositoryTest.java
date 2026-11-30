package dev.techlabs.staffplatform.features.googlereviews;

import dev.techlabs.staffplatform.navigation.NavigationItem;
import dev.techlabs.staffplatform.navigation.NavigationProvider;
import dev.techlabs.staffplatform.navigation.NavigationTree;
import okhttp3.HttpUrl;
import org.junit.Test;
import static org.junit.Assert.*;

public class GoogleReviewsRepositoryTest {
    @Test public void encodesSearchSeparatelyFromFiltersAndPage() {
        String search = "Pad Thai & stars=1/ข้าว";
        HttpUrl url = HttpUrl.get("https://staff.example/"
                + GoogleReviewsRepository.reviewPath(search, 1, 4, 2, 3));
        assertEquals(search, url.queryParameter("query"));
        assertEquals("featured", url.queryParameter("publication"));
        assertEquals("4", url.queryParameter("stars"));
        assertEquals("highest", url.queryParameter("sort"));
        assertEquals("3", url.queryParameter("page"));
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
