package au.com.nakornthai.restaurant.holidays;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Resolves calendar definitions only. This service never changes or charges an order. */
@Service
@RequiredArgsConstructor
public class HolidaySurchargeResolver {
    private final HolidayDefinitionRepository holidays;

    public record Match(UUID id, String name, BigDecimal percentage) {
        public static Match none() { return new Match(null, null, new BigDecimal("0.00")); }
    }

    /** The clock instant and zone must come from the same authoritative restaurant schedule. */
    public static LocalDate immediateDate(Instant instant, ZoneId restaurantZone) {
        return Objects.requireNonNull(instant).atZone(Objects.requireNonNull(restaurantZone)).toLocalDate();
    }

    @Transactional(readOnly = true)
    public Match resolve(LocalDate date) {
        return resolve(date, holidays.findByActiveTrue());
    }

    static Match resolve(LocalDate date, Collection<HolidayDefinition> definitions) {
        Objects.requireNonNull(date);
        return definitions.stream()
                .filter(HolidayDefinition::isActive)
                .filter(row -> row.getSurchargePercentage().signum() > 0)
                .filter(row -> matches(row, date))
                .sorted(Comparator.comparing(HolidayDefinition::getSurchargePercentage).reversed()
                        .thenComparing(row -> row.getId().toString()))
                .map(row -> new Match(row.getId(), row.getName(), row.getSurchargePercentage()))
                .findFirst().orElseGet(Match::none);
    }

    private static boolean matches(HolidayDefinition row, LocalDate date) {
        if (row.getRecurrence() == HolidayRecurrence.ONE_TIME) {
            return !date.isBefore(row.getStartDate()) && !date.isAfter(row.getEndDate());
        }
        // A crossing-year period can begin in either the current or previous year.
        return contains(row, date, date.getYear()) || contains(row, date, date.getYear() - 1);
    }

    private static boolean contains(HolidayDefinition row, LocalDate date, int year) {
        return row.getRecurrence().occurrenceStartingIn(row.getStartDate(), row.getEndDate(), year)
                .filter(period -> !date.isBefore(period.start()) && !date.isAfter(period.end()))
                .isPresent();
    }
}
