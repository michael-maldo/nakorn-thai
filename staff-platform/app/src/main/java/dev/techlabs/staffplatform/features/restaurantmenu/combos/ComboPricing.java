package dev.techlabs.staffplatform.features.restaurantmenu.combos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

final class ComboPricing {
    private ComboPricing() {}

    static Long parse(String input) {
        if (input == null || !input.trim().matches("[0-9]+([.,][0-9]{1,2})?")) return null;
        try {
            long value = new BigDecimal(input.trim().replace(',', '.')).movePointRight(2).longValueExact();
            return value > 0 ? value : null;
        } catch (ArithmeticException tooLarge) { return null; }
    }

    static String dollars(Long minor) {
        return minor == null ? "Unavailable" : "$" + BigDecimal.valueOf(minor, 2).toPlainString();
    }

    static String savings(long amount, long standard) {
        if (amount <= 0 || standard <= 0) return "";
        return String.format(Locale.ROOT, "%s · %s%%", dollars(amount), BigDecimal.valueOf(amount)
                .movePointRight(2).divide(BigDecimal.valueOf(standard), 2, RoundingMode.HALF_UP));
    }
}
