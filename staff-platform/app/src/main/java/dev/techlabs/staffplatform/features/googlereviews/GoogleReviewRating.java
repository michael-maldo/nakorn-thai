package dev.techlabs.staffplatform.features.googlereviews;

import java.text.NumberFormat;
import java.util.Locale;

final class GoogleReviewRating {
    private GoogleReviewRating() {}

    static String format(String value, Locale locale, String unavailable) {
        double rating;
        try {
            rating = Double.parseDouble(value);
        } catch (NumberFormatException invalid) {
            return unavailable;
        }
        if (!Double.isFinite(rating) || rating < 0 || rating > 5) return unavailable;
        NumberFormat format = NumberFormat.getNumberInstance(locale);
        format.setMinimumFractionDigits(1);
        format.setMaximumFractionDigits(1);
        return format.format(rating);
    }
}
