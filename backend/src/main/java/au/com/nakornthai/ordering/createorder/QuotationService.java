package au.com.nakornthai.ordering.createorder;

import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** A separate secret is required; no authentication or tracking key is reused. */
@Service
public class QuotationService {
    private final QuotationTokens tokens;
    private final Clock clock;
    private final Duration validity;

    public QuotationService(Clock clock,
            @Value("${nakorn.quotation.signing-key-base64:}") String signingKey,
            @Value("${nakorn.quotation.validity-seconds:300}") long validitySeconds) {
        if (validitySeconds < 30 || validitySeconds > 900)
            throw new IllegalArgumentException("Quotation validity must be between 30 and 900 seconds");
        this.clock = clock;
        validity = Duration.ofSeconds(validitySeconds);
        if (signingKey.isBlank()) {
            tokens = null;
        } else {
            try {
                tokens = new QuotationTokens(Base64.getDecoder().decode(signingKey), clock, validity);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Invalid quotation signing key configuration", ex);
            }
        }
    }

    public boolean isConfigured() { return tokens != null; }

    private QuotationTokens configured() {
        if (tokens == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Quotation service unavailable");
        return tokens;
    }

    public QuotationTokens.Issued issue(byte[] fingerprint) { return configured().issue(fingerprint); }
    public QuotationTokens.Issued issue(EffectiveOrderPricing.Result pricing) {
        if (tokens == null && !pricing.requiresQuotation()) {
            return new QuotationTokens.Issued(null, clock.instant().plus(validity));
        }
        return issue(pricing.fingerprint());
    }

    public QuotationTokens.Result verify(String token, byte[] fingerprint) { return configured().verify(token, fingerprint); }
}
