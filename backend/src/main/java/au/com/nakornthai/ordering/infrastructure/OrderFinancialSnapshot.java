package au.com.nakornthai.ordering.infrastructure;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Persisted order pricing; monetary amounts are in AUD minor units. */
public record OrderFinancialSnapshot(long baseTotalMinor, UUID holidayDefinitionId, String holidayName,
        BigDecimal holidaySurchargePercentage, long holidaySurchargeMinor, LocalDate holidayApplicableDate) {
    public static OrderFinancialSnapshot from(OrderJpaEntity order) {
        return new OrderFinancialSnapshot(order.getBaseTotalMinor() == null ? order.getTotalMinor() : order.getBaseTotalMinor(),
                order.getHolidayDefinitionId(), order.getHolidayName(), order.getHolidaySurchargePercentage(),
                order.getHolidaySurchargeMinor(), order.getHolidayApplicableDate());
    }
}
