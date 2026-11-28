package au.com.nakornthai.ordering.createorder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Purpose-specific stateless quote authentication. The caller supplies the SHA-256 digest of
 * the canonical authoritative quote, not an amount supplied by a client.
 */
public final class QuotationTokens {
    private static final String PURPOSE = "nakorn-order-quotation-v1";
    private final byte[] key;
    private final Clock clock;
    private final Duration lifetime;

    public QuotationTokens(byte[] key, Clock clock, Duration lifetime) {
        if (key == null || key.length < 32) throw new IllegalArgumentException("Quotation signing key must contain at least 32 bytes");
        if (lifetime == null || lifetime.compareTo(Duration.ofSeconds(30)) < 0
                || lifetime.compareTo(Duration.ofMinutes(15)) > 0)
            throw new IllegalArgumentException("Quotation lifetime must be between 30 seconds and 15 minutes");
        this.key = key.clone(); this.clock = Objects.requireNonNull(clock); this.lifetime = lifetime;
    }

    public record Issued(String token, Instant expiresAt) {}
    public enum Result { VALID, INVALID, EXPIRED, CHANGED }

    public Issued issue(byte[] digest) {
        if (digest == null || digest.length != 32) throw new IllegalArgumentException("Expected SHA-256 digest");
        long issued = clock.instant().getEpochSecond();
        long expires = Math.addExact(issued, lifetime.toSeconds());
        String payload = "1." + issued + "." + expires + "." + HexFormat.of().formatHex(digest);
        return new Issued(payload + "." + HexFormat.of().formatHex(mac(payload)), Instant.ofEpochSecond(expires));
    }

    public Result verify(String token, byte[] expectedDigest) {
        if (token == null || token.length() > 256 || expectedDigest == null || expectedDigest.length != 32)
            return Result.INVALID;
        String[] parts = token.split("\\.", -1);
        if (parts.length != 5 || !parts[0].equals("1") || !parts[3].matches("[0-9a-f]{64}")
                || !parts[4].matches("[0-9a-f]{64}") || !parts[1].matches("[0-9]{1,12}")
                || !parts[2].matches("[0-9]{1,12}")) return Result.INVALID;
        try {
            long issued = Long.parseLong(parts[1]), expires = Long.parseLong(parts[2]);
            String payload = String.join(".", parts[0], parts[1], parts[2], parts[3]);
            if (!MessageDigest.isEqual(mac(payload), HexFormat.of().parseHex(parts[4]))
                    || expires <= issued || expires - issued > lifetime.toSeconds()
                    || issued > clock.instant().getEpochSecond() + 30) return Result.INVALID;
            if (clock.instant().getEpochSecond() >= expires) return Result.EXPIRED;
            return MessageDigest.isEqual(HexFormat.of().parseHex(parts[3]), expectedDigest) ? Result.VALID : Result.CHANGED;
        } catch (IllegalArgumentException failure) { return Result.INVALID; }
    }

    private byte[] mac(String payload) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(key, "HmacSHA256"));
            hmac.update(PURPOSE.getBytes(StandardCharsets.US_ASCII));
            hmac.update((byte) 0);
            return hmac.doFinal(payload.getBytes(StandardCharsets.US_ASCII));
        } catch (java.security.GeneralSecurityException failure) { throw new IllegalStateException(failure); }
    }
}
