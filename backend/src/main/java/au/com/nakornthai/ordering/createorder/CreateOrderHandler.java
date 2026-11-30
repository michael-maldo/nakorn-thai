package au.com.nakornthai.ordering.createorder;
import au.com.nakornthai.ordering.infrastructure.*;
import au.com.nakornthai.notification.contactverification.ContactVerificationHandler;
import au.com.nakornthai.notification.orderconfirmation.SendOrderConfirmationHandler;
import au.com.nakornthai.notification.orderconfirmation.SendOrderConfirmationCommand;
import au.com.nakornthai.notification.domain.ContactDestination;
import au.com.nakornthai.notification.domain.NotificationType;
import jakarta.persistence.*;
import au.com.nakornthai.restaurant.orderingsettings.OrderingSettingsHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.Clock;
import au.com.nakornthai.restaurant.availability.RestaurantAvailabilityService;
import au.com.nakornthai.restaurant.domain.RestaurantClosedException;
import java.util.*;

@Service
public class CreateOrderHandler {
    private final EntityManager em;
    private final OrderMapper mapper;
    private final OrderingSettingsHandler ordering;
    private final RestaurantAvailabilityService availability;
    private final Clock clock;
    private final ContactVerificationHandler verification;
    private final SendOrderConfirmationHandler notifications;
    private final OrderPricingService pricing;
    private EffectiveOrderPricing effectivePricing;
    private QuotationService quotations;
    @org.springframework.beans.factory.annotation.Autowired
    public void configureQuotation(EffectiveOrderPricing pricing, QuotationService quotations) {
        this.effectivePricing = pricing;
        this.quotations = quotations;
    }
    private au.com.nakornthai.restaurant.configuration.RuntimeConfiguration configuration;
    @org.springframework.beans.factory.annotation.Autowired public void configure(au.com.nakornthai.restaurant.configuration.RuntimeConfiguration configuration){this.configuration=configuration;}
    private boolean paypalEnabled;
    private boolean payidEnabled;
    public CreateOrderHandler(EntityManager em, OrderMapper mapper, OrderingSettingsHandler ordering, RestaurantAvailabilityService availability, Clock clock, ContactVerificationHandler verification, SendOrderConfirmationHandler notifications) {
        this(em, mapper, ordering, availability, clock, verification, notifications, new OrderPricingService(em));
    }
    @org.springframework.beans.factory.annotation.Autowired
    public CreateOrderHandler(EntityManager em, OrderMapper mapper, OrderingSettingsHandler ordering, RestaurantAvailabilityService availability, Clock clock, ContactVerificationHandler verification, SendOrderConfirmationHandler notifications, OrderPricingService pricing) {
        this.em=em; this.mapper=mapper; this.ordering=ordering; this.availability=availability; this.clock=clock;this.verification=verification;this.notifications=notifications;this.pricing=pricing;
    }
    public boolean enabled() { return ordering.status().enabled(); }
    public boolean phoneRequired(){return configuration==null||configuration.snapshot().flag("orderPhoneRequired");}
    public OrderingSettingsHandler.Status orderingStatus() {
        var status = ordering.status();
        if (status.enabled() && configuration != null) {
            var c = configuration.snapshot();
            if (c.flag("orderPhoneRequired") && !au.com.nakornthai.restaurant.configuration.ConfigurationFields.verifyConfigured(c))
                return new OrderingSettingsHandler.Status(false, "CONTACT_VERIFICATION_UNAVAILABLE", "Online ordering is temporarily unavailable.");
        }
        return status;
    }
    public static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    @Transactional
    public CreateOrderResponse handle(CreateOrderRequest request) {
        // Transaction lock serializes retries of the same idempotency key across instances.
        em.createNativeQuery("SELECT pg_advisory_xact_lock(:key)", Object.class)
                .setParameter("key", request.requestId().getMostSignificantBits() ^ request.requestId().getLeastSignificantBits()).getSingleResult();
        String fingerprint = hash(java.util.stream.Stream.of(request.customerName(), request.phone(), request.notes(), fingerprintLines(request)).map(value -> value.length() + ":" + value).collect(java.util.stream.Collectors.joining()));
        if(request.email()!=null && !request.email().isBlank()) fingerprint=hash(fingerprint+":"+request.email().trim().toLowerCase(Locale.ROOT));
        String paymentMethod=request.paymentMethod()==null?"PAY_AT_RESTAURANT":request.paymentMethod();
        if(!paymentMethod.equals("PAY_AT_RESTAURANT"))fingerprint=hash(fingerprint+":"+paymentMethod);
        var existing = em.find(OrderJpaEntity.class, request.requestId());
        if (existing != null) {
            if (!existing.getTrackingHash().equals(hash(request.trackingToken())) || !existing.getRequestHash().equals(fingerprint))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This checkout was already submitted with different details");
            return mapper.map(existing, false);
        }
        boolean hasCombos = request.items().stream().anyMatch(line -> line.comboId() != null);
        if (hasCombos && "PAYID".equals(paymentMethod))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select PayPal or Pay in Store for Combo Meals");
        if (hasCombos && effectivePricing == null)
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Quotation service unavailable");
        String phone=ContactDestination.normalizeMobile(request.phone());
        ordering.requireAcceptingOrders();
        var config=configuration==null?null:configuration.snapshot();
        boolean paypalAvailable=config==null?paypalEnabled:config.flag("paypalEnabled")&&config.configured("PAYPAL")&&(!config.text("environment").equals("live")||!config.flag("paypalDashboardManaged")||config.flag("paypalValidated"));
        boolean payidAvailable=config==null?payidEnabled:config.flag("payidEnabled")&&config.configured("PAYID");
        if((paymentMethod.equals("PAYPAL")&&!paypalAvailable) || (paymentMethod.equals("PAYID")&&!payidAvailable) || (paymentMethod.equals("PAY_AT_RESTAURANT")&&config!=null&&!config.flag("payAtRestaurantEnabled")))throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Selected payment method is unavailable");
        Instant checkoutAt = clock.instant();
        var restaurantSchedule = availability.schedule();
        if (!restaurantSchedule.isOpen(checkoutAt)) throw new RestaurantClosedException();
        var order = new OrderJpaEntity(); order.setId(request.requestId());
        order.setPaymentMethod(paymentMethod);
        order.setTrackingHash(hash(request.trackingToken())); order.setRequestHash(fingerprint);
        order.setCustomerName(request.customerName().trim()); order.setPhone(phone); order.setNotes(request.notes().trim());
        order.setEmail(request.email()==null || request.email().isBlank()?null:ContactDestination.normalize("EMAIL",request.email()));
        order.setCreatedAt(checkoutAt); order.setUpdatedAt(checkoutAt);
        if (effectivePricing == null) {
            // Compatibility for callers constructing this handler directly in existing unit tests.
            var priced = pricing.price(order, request.items(), checkoutAt, restaurantSchedule);
            order.setBaseTotalMinor(priced.totalMinor());
            order.setTotalMinor(priced.totalMinor());
            order.setHolidayApplicableDate(checkoutAt.atZone(restaurantSchedule.timezone()).toLocalDate());
            order.getItems().addAll(priced.items());
        } else {
            EffectiveOrderPricing.Result priced;
            try {
                priced = effectivePricing.price(order, request.items(), checkoutAt, restaurantSchedule);
            } catch (ResponseStatusException error) {
                if (request.quotationToken() != null && error.getStatusCode().value() == 409)
                    throw new QuotationException("QUOTATION_STALE");
                throw error;
            }
            if (request.quotationToken() != null) {
                switch (quotations.verify(request.quotationToken(), priced.fingerprint())) {
                    case VALID -> { }
                    case INVALID -> throw new QuotationException("QUOTATION_INVALID");
                    case EXPIRED -> throw new QuotationException("QUOTATION_EXPIRED");
                    case CHANGED -> throw new QuotationException("QUOTATION_STALE");
                }
            } else if (priced.requiresQuotation()) {
                throw new QuotationException("QUOTATION_REQUIRED");
            }
            var financial = priced.financial();
            order.setBaseTotalMinor(financial.baseTotalMinor());
            order.setHolidayDefinitionId(financial.holidayDefinitionId());
            order.setHolidayName(financial.holidayName());
            order.setHolidaySurchargePercentage(financial.holidaySurchargePercentage());
            order.setHolidaySurchargeMinor(financial.holidaySurchargeMinor());
            order.setHolidayApplicableDate(financial.holidayApplicableDate());
            order.setTotalMinor(priced.totalMinor());
            order.getItems().addAll(priced.items().items());
            order.setComboLines(priced.items().combos());
        }
        boolean verified=verification.consumeForOrder(request.phoneVerificationId(),phone,request.requestId());
        order.setPhoneVerified(verified);
        if((config==null||config.flag("orderPhoneRequired"))&&!verified)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Verify your mobile by SMS before placing an order");
        em.persist(order); em.flush();
        var event = new OrderEventJpaEntity(); event.setOrderId(order.getId()); event.setStatus("NEW");
        event.setActor("CUSTOMER"); event.setCreatedAt(order.getCreatedAt()); em.persist(event);
        notifications.handle(new SendOrderConfirmationCommand(order.getId(),NotificationType.ORDER_RECEIVED,order.isPhoneVerified()?order.getPhone():null,order.getEmail(),order.getCustomerName(),order.getTotalMinor(),null,restaurantSchedule.timezone()));
        return mapper.map(order, false);
    }
    static String fingerprintLines(CreateOrderRequest request) {
        // Preserve the old record representation solely for legacy replays.
        if (request.items().stream().allMatch(l -> l.comboId() == null && l.collectionId() == null && l.selectedOptions().isEmpty()))
            return request.items().stream().map(l -> "Line[variationId=" + l.variationId() + ", quantity=" + l.quantity()
                    + ", expectedUnitPriceMinor=" + l.expectedUnitPriceMinor() + "]")
                    .collect(java.util.stream.Collectors.joining(", ", "[", "]"));
        return request.items().stream().sorted(Comparator.comparing(CreateOrderRequest.Line::configurationKey))
                .map(l -> l.configurationKey() + ":" + l.quantity() + ":" + l.expectedUnitPriceMinor())
                .collect(java.util.stream.Collectors.joining("|", "v1[", "]"));
    }
}
