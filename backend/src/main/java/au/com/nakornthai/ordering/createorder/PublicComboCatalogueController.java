package au.com.nakornthai.ordering.createorder;

import au.com.nakornthai.restaurant.availability.RestaurantAvailabilityService;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PublicComboCatalogueController {
    private final ComboOrderPricing combos;
    private final CreateOrderHandler orders;
    private final RestaurantAvailabilityService availability;
    private final QuotationService quotations;
    private final Clock clock;

    @GetMapping("/api/menu/combos")
    @Transactional
    public ResponseEntity<List<ComboOrderPricing.Offer>> list() {
        var offers = combos.enabled() && quotations.isConfigured() && orders.orderingStatus().enabled()
                ? combos.offers(clock.instant(), availability.schedule())
                : List.<ComboOrderPricing.Offer>of();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(offers);
    }
}
