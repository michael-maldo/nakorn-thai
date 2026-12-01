package dev.techlabs.staffplatform.features.googlereviews;

import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class GoogleReviewRatingTest {
    @Test public void formatsOneDecimalUsingDisplayLocale() {
        assertEquals("4.6", GoogleReviewRating.format("4.599999904632568", Locale.ENGLISH, "—"));
        assertEquals("4,6", GoogleReviewRating.format("4.599999904632568", Locale.GERMAN, "—"));
        assertEquals("5.0", GoogleReviewRating.format("5", Locale.ENGLISH, "—"));
    }

    @Test public void usesPlaceholderForUnavailableRatings() {
        for (String invalid : new String[]{"", "NaN", "Infinity", "-1", "6"})
            assertEquals("—", GoogleReviewRating.format(invalid, Locale.ENGLISH, "—"));
    }
}
