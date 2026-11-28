package au.com.nakornthai.ordering.createorder;

import java.time.*;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class QuotationTokensTest {
    private final byte[] key = new byte[32];
    private final Instant now = Instant.parse("2028-01-01T00:00:00Z");
    private QuotationTokens signer(Instant time) {
        return new QuotationTokens(key, Clock.fixed(time, ZoneOffset.UTC), Duration.ofMinutes(5));
    }
    @Test void authenticatesDigestAndRejectsTamperingAndExpiry() {
        byte[] digest = new byte[32]; Arrays.fill(digest, (byte) 1);
        var issued = signer(now).issue(digest);
        assertEquals(now.plusSeconds(300), issued.expiresAt());
        assertEquals(QuotationTokens.Result.VALID, signer(now).verify(issued.token(), digest));
        byte[] changed = digest.clone(); changed[0] = 2;
        assertEquals(QuotationTokens.Result.CHANGED, signer(now).verify(issued.token(), changed));
        assertEquals(QuotationTokens.Result.EXPIRED, signer(now.plusSeconds(300)).verify(issued.token(), digest));
        String tampered = issued.token().substring(0, issued.token().length()-1)
                + (issued.token().endsWith("0") ? "1" : "0");
        assertEquals(QuotationTokens.Result.INVALID, signer(now).verify(tampered, digest));
        assertEquals(QuotationTokens.Result.INVALID, signer(now).verify("bad", digest));
    }
    @Test void validatesKeyAndLifetime() {
        assertThrows(IllegalArgumentException.class, () -> new QuotationTokens(new byte[31], Clock.systemUTC(), Duration.ofMinutes(5)));
        assertThrows(IllegalArgumentException.class, () -> new QuotationTokens(key, Clock.systemUTC(), Duration.ofHours(1)));
    }
}
