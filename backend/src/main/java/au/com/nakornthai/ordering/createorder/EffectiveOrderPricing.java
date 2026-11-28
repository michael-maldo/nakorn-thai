package au.com.nakornthai.ordering.createorder;

import au.com.nakornthai.ordering.infrastructure.OrderFinancialSnapshot;
import au.com.nakornthai.ordering.infrastructure.OrderJpaEntity;
import au.com.nakornthai.restaurant.domain.RestaurantSchedule;
import au.com.nakornthai.restaurant.holidays.HolidaySurchargeCalculation;
import au.com.nakornthai.restaurant.holidays.HolidaySurchargeResolver;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Shared, transaction-bound effective pricing for quotation and checkout. */
@Service
public class EffectiveOrderPricing {
    private final OrderPricingService pricing;
    private final HolidaySurchargeResolver holidays;
    private final boolean enabled;

    public EffectiveOrderPricing(OrderPricingService pricing, HolidaySurchargeResolver holidays,
            @Value("${nakorn.holiday-surcharge.enabled:false}") boolean enabled) {
        this.pricing = pricing;
        this.holidays = holidays;
        this.enabled = enabled;
    }

    public record Result(OrderPricingService.PricedOrder items, OrderFinancialSnapshot financial,
                         long totalMinor, boolean surchargeEnabled) {
        public byte[] fingerprint() {
            return QuotationFingerprint.calculate(items.items(), financial, totalMinor, "AUD", surchargeEnabled);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Result price(OrderJpaEntity order, List<CreateOrderRequest.Line> lines, Instant at, RestaurantSchedule schedule) {
        var priced = pricing.price(order, lines, at, schedule);
        var date = HolidaySurchargeResolver.immediateDate(at, schedule.timezone());
        var holiday = enabled ? holidays.resolve(date) : HolidaySurchargeResolver.Match.none();
        var calculation = HolidaySurchargeCalculation.calculate(priced.totalMinor(), holiday.percentage());
        var snapshot = new OrderFinancialSnapshot(priced.totalMinor(), holiday.id(), holiday.name(),
                calculation.percentage(), calculation.surchargeMinor(), date);
        return new Result(priced, snapshot, calculation.totalMinor(), enabled);
    }
}
