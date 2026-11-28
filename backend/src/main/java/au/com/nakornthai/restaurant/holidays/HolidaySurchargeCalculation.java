package au.com.nakornthai.restaurant.holidays;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/** Checked AUD minor-unit arithmetic; the caller supplies the post-discount eligible total. */
public final class HolidaySurchargeCalculation {
    private static final BigDecimal MAX = new BigDecimal("100.00");
    private HolidaySurchargeCalculation() {}

    public record Result(long eligibleMinor, BigDecimal percentage, long surchargeMinor, long totalMinor) {}

    public static Result calculate(long eligibleMinor, BigDecimal percentage) {
        Objects.requireNonNull(percentage);
        if (eligibleMinor < 0 || percentage.signum() < 0 || percentage.compareTo(MAX) > 0 || percentage.scale() > 2)
            throw new IllegalArgumentException("Invalid holiday surcharge inputs");
        long surcharge = BigDecimal.valueOf(eligibleMinor).multiply(percentage)
                .divide(new BigDecimal("100"), 0, RoundingMode.HALF_UP).longValueExact();
        return new Result(eligibleMinor, percentage, surcharge, Math.addExact(eligibleMinor, surcharge));
    }
}
