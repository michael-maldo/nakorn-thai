package au.com.nakornthai.restaurant.googlereviews;

import au.com.nakornthai.restaurant.configuration.CredentialCipher;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import static au.com.nakornthai.restaurant.googlereviews.GoogleBusinessClient.digest;

@Service
class GoogleReviewsService {
    // The existing backend schema enforces a single restaurant, with ID 1.
    private static final short RESTAURANT = 1;
    private static final Logger log = LoggerFactory.getLogger(GoogleReviewsService.class);
    private static final String CREDENTIAL = "google-reviews:restaurant:1";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final TransactionTemplate credentialWrites;
    private final GoogleBusinessClient google;
    private final CredentialCipher cipher;
    private final Clock clock;
    private final boolean integrationEnabled;
    private final Duration maximumSnapshotAge;
    private volatile CachedSnapshot cached;
    private volatile CachedLocation cachedLocation;
    private final Object tokenRenewal = new Object();
    private final java.util.concurrent.atomic.AtomicReference<AccessToken> accessToken =
            new java.util.concurrent.atomic.AtomicReference<>();
    private final AtomicBoolean syncing = new AtomicBoolean();
    private final AtomicBoolean locationNeedsSync = new AtomicBoolean();
    private final TaskScheduler scheduler;

    record Settings(boolean enabled, int maximum, String ordering) {}
    record Status(String state, boolean configured, String configurationStatus, boolean publicUseApproved, String businessName,
                  String location, String locationAddress, String mapsUrl, Instant lastAttempt, Instant lastSuccess, String error,
                  Integer totalReviews, Double rating, long featuredCount, boolean snapshotAvailable) {}
    record Review(String id, String reviewer, int stars, String comment, Instant created,
                  Instant updated, String reply, boolean featured, Instant selectedAt, String attribution) {}
    record PublicReview(String reviewer, int stars, String comment, Instant created, String attribution) {}
    record PublicFeed(boolean enabled, boolean curated, List<PublicReview> reviews) {}
    record Page(List<Review> reviews, int total, int featuredCount, boolean hasMore) {}
    private record Connection(String credential, String location, boolean expired, UUID generation,
                              Instant lastAttempt, Instant lastSuccess, String error, Settings settings) {}
    private record CachedSnapshot(UUID generation, Instant expires, GoogleBusinessClient.Snapshot snapshot) {}
    private record CachedLocation(UUID generation, Instant expires, GoogleBusinessClient.Location location) {}
    private record AccessToken(UUID generation, String value, Instant reusableUntil) {}
    private record OAuthAttempt(String hash, UUID session, UUID generation, String verifier, String pending, String error) {}

    GoogleReviewsService(JdbcTemplate jdbc, TransactionTemplate transactions, GoogleBusinessClient google,
                         CredentialCipher cipher, Clock clock,
                         @Value("${GOOGLE_REVIEWS_ENABLED:true}") boolean integrationEnabled,
                         @Value("${google.reviews.sync-delay-ms:${GOOGLE_REVIEWS_SYNC_DELAY_MS:3600000}}") long delay,
                         @Qualifier("googleReviewsScheduler") TaskScheduler scheduler) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        credentialWrites = new TransactionTemplate(transactions.getTransactionManager());
        credentialWrites.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.google = google;
        this.cipher = cipher;
        this.clock = clock;
        this.scheduler = scheduler;
        this.integrationEnabled = integrationEnabled;
        maximumSnapshotAge = Duration.ofMillis(Math.min(Math.max(delay, 60_000L), 6_900_000L) + 300_000L);
    }

    private String configurationStatus() {
        if (!integrationEnabled) return "DISABLED";
        var oauth = google.configuration();
        if (oauth != GoogleBusinessClient.OAuthConfiguration.READY) return oauth.name();
        return cipher.available() ? "READY" : "CREDENTIAL_STORAGE_UNAVAILABLE";
    }

    boolean configured() { return configurationStatus().equals("READY"); }

    String connect(UUID session) {
        if (!configured()) throw error(HttpStatus.SERVICE_UNAVAILABLE, "Google Reviews setup is incomplete. Check the connection status.");
        String state = random();
        String verifier = random();
        transactions.executeWithoutResult(tx -> {
            Connection connection = connection(true);
            jdbc.update("delete from google_review_oauth where restaurant_id=? and staff_session_id=?", RESTAURANT, session);
            jdbc.update("""
                    insert into google_review_oauth(state_hash, restaurant_id, staff_session_id, generation, verifier, expires_at)
                    values (?,?,?,?,?,now() + interval '10 minutes')
                    """, digest(state), RESTAURANT, session, connection.generation(),
                    cipher.encrypt(CREDENTIAL + ":state:" + digest(state), verifier));
        });
        return google.authorize(state, verifier).toString();
    }

    boolean callback(String state, String code) {
        if (!configured() || state == null || !state.matches("[A-Za-z0-9_-]{43}")) return false;
        String hash = digest(state);
        var attempts = jdbc.query("""
                update google_review_oauth o set consumed=true, verifier=''
                from google_review_oauth original, staff_session s, staff_user u, google_review_connection c
                where o.state_hash=? and original.state_hash=o.state_hash and not o.consumed
                    and o.expires_at>now() and s.id=o.staff_session_id and s.revoked_at is null
                    and s.expires_at>now() and u.id=s.user_id and u.enabled and u.role='ADMIN'
                    and c.restaurant_id=o.restaurant_id and c.generation=o.generation and o.restaurant_id=?
                returning o.state_hash,o.staff_session_id,o.generation,original.verifier,o.pending_credential,o.error
                """, this::oauth, hash, RESTAURANT);
        if (attempts.isEmpty()) return false;
        String failure = "Google authorization was cancelled.";
        if (code != null && !code.isBlank() && code.length() <= 4096) {
            try {
                var token = google.exchange(code, cipher.decrypt(CREDENTIAL + ":state:" + hash, attempts.getFirst().verifier()));
                if (token.refresh() != null && !token.refresh().isBlank()) {
                    return jdbc.update("""
                            update google_review_oauth set pending_credential=?
                            where state_hash=? and expires_at>now() and exists (
                                select 1 from staff_session s join staff_user u on u.id=s.user_id
                                where s.id=staff_session_id and s.revoked_at is null and s.expires_at>now()
                                and u.enabled and u.role='ADMIN')
                            """, cipher.encrypt(CREDENTIAL, token.refresh()), hash) == 1;
                }
                failure = "Google did not grant offline access. Reconnect and approve access.";
            } catch (GoogleBusinessClient.Failure e) {
                failure = e.getMessage();
            } catch (IllegalStateException unreadable) {
                failure = "Stored Google authorization is unreadable. Check credential configuration.";
            }
        }
        jdbc.update("update google_review_oauth set error=? where state_hash=?", failure, hash);
        return false;
    }

    Status finish(UUID session) {
        if (!configured()) throw error(HttpStatus.SERVICE_UNAVAILABLE, "Google Reviews setup is incomplete.");
        transactions.executeWithoutResult(tx -> {
            Connection current = connection(true);
            var attempts = jdbc.query("""
                    select * from google_review_oauth where staff_session_id=? and restaurant_id=?
                      and generation=? and expires_at>now() and consumed
                    """, this::oauth, session, RESTAURANT, current.generation());
            if (attempts.isEmpty()) return;
            var attempt = attempts.getFirst();
            if (attempt.pending() == null) return;
            jdbc.update("""
                    update google_review_connection set refresh_credential=?, location_resource=null, location_title=null, location_address=null, maps_url=null, metadata_loaded_at=null,
                       authorization_expired=false, generation=?, last_attempt=null,last_success=null,sync_error=null,total_reviews=null,overall_rating=null
                    where restaurant_id=?
                    """, attempt.pending(), UUID.randomUUID(), RESTAURANT);
            jdbc.update("delete from google_review_oauth where restaurant_id=?", RESTAURANT);
            jdbc.update("delete from google_review_selection where restaurant_id=?", RESTAURANT);
            txAfterCommit(() -> retireConnection(current.generation()));
        });
        return status(session);
    }

    Status status(UUID session) {
        Connection connection = connection(false);
        var snapshot = snapshot(connection);
        boolean pending = false;
        boolean received = false;
        String oauthError = null;
        if (session != null) {
            var attempts = jdbc.query("""
                    select * from google_review_oauth where staff_session_id=? and restaurant_id=?
                      and expires_at>now() and generation=?
                    """, this::oauth, session, RESTAURANT, connection.generation());
            pending = !attempts.isEmpty() && attempts.getFirst().error() == null;
            if (!attempts.isEmpty()) {
                oauthError = attempts.getFirst().error();
                received = attempts.getFirst().pending() != null;
            }
        }
        String state = syncing.get() ? "SYNCING" : received ? "AUTHORIZATION_RECEIVED" : pending ? "AUTHORIZATION_REQUIRED"
                : connection.expired() ? "EXPIRED" : oauthError != null ? "ERROR"
                : connection.credential() == null ? "DISCONNECTED" : connection.location() == null ? "LOCATION_REQUIRED"
                : connection.error() != null ? "ERROR" : "CONNECTED";
        String readiness = configurationStatus();
        boolean showLocation = readiness.equals("READY") && !connection.expired();
        var metadata = showLocation ? locationMetadata(connection) : null;
        return new Status(state, readiness.equals("READY"), readiness, false,
                metadata == null ? null : metadata.title(), showLocation ? connection.location() : null,
                metadata == null ? null : metadata.address(), metadata == null ? null : metadata.mapsUrl(),
                connection.lastAttempt(), connection.lastSuccess(), oauthError != null ? oauthError : connection.error(),
                snapshot == null ? null : snapshot.total(), snapshot == null ? null : snapshot.rating(), 0, snapshot != null);
    }

    List<GoogleBusinessClient.Location> locations() {
        return locations(connection(false)).locations();
    }

    private GoogleBusinessClient.LocationListing locations(Connection connection) {
        try { return withAccess(connection, google::locations); }
        catch (GoogleBusinessClient.Failure e) {
            markExpired(connection, e);
            throw error(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    void location(String resource) {
        Connection original = connection(false);
        var listing = locations(original);
        GoogleBusinessClient.Location selected = listing.locations().stream().filter(item -> item.resource().equals(resource))
                .findFirst().orElseThrow(() -> error(HttpStatus.BAD_REQUEST, "Choose an accessible Google location."));
        UUID generation = UUID.randomUUID();
        transactions.executeWithoutResult(tx -> {
            Connection current = connection(true);
            if (!current.generation().equals(original.generation()))
                throw error(HttpStatus.CONFLICT, "The Google connection changed. Reload locations.");
            jdbc.update("""
                    update google_review_connection set location_resource=?,location_title=null,location_address=null,maps_url=null,metadata_loaded_at=null,generation=?,
                        last_attempt=null,last_success=null,sync_error=null,total_reviews=null,overall_rating=null where restaurant_id=?
                    """, selected.resource(), generation, RESTAURANT);
            jdbc.update("delete from google_review_selection where restaurant_id=?", RESTAURANT);
            txAfterCommit(() -> {
                retireConnection(current.generation());
                cacheLocation(generation, selected, listing.reusableUntil());
            });
        });
        locationNeedsSync.set(true);
        enqueueSync();
    }

    boolean disconnect() {
        return Boolean.TRUE.equals(transactions.execute(tx -> {
            Connection current = connection(true);
            boolean revoked = revoke(current);
            jdbc.update("""
                    update google_review_connection set refresh_credential=null, location_resource=null, location_title=null, location_address=null, maps_url=null, metadata_loaded_at=null,
                        authorization_expired=false, generation=?, last_attempt=null,last_success=null,sync_error=null,total_reviews=null,overall_rating=null
                    where restaurant_id=?
                    """, UUID.randomUUID(), RESTAURANT);
            jdbc.update("delete from google_review_oauth where restaurant_id=?", RESTAURANT);
            jdbc.update("delete from google_review_selection where restaurant_id=?", RESTAURANT);
            txAfterCommit(() -> retireConnection(current.generation()));
            return revoked;
        }));
    }

    private boolean revoke(Connection connection) {
        if (connection.credential() == null) return true;
        if (!configured()) return false;
        try {
            return google.revoke(cipher.decrypt(CREDENTIAL, connection.credential()));
        } catch (IllegalStateException unreadable) {
            return false;
        }
    }

    @Scheduled(fixedDelayString = "${google.reviews.sync-delay-ms:${GOOGLE_REVIEWS_SYNC_DELAY_MS:3600000}}", initialDelay = 10000,
            scheduler = "googleReviewsScheduler")
    public void scheduledSync() {
        if (configured()) sync();
    }

    @Scheduled(fixedDelay = 60000, scheduler = "googleReviewsScheduler")
    public void cleanup() {
        jdbc.update("""
                delete from google_review_oauth o where expires_at<=now() or not exists (
                    select 1 from staff_session s join staff_user u on u.id=s.user_id
                    where s.id=o.staff_session_id and s.revoked_at is null and s.expires_at>now()
                    and u.enabled and u.role='ADMIN')
                """);
        jdbc.update("""
                update google_review_connection set location_title=null, location_address=null, maps_url=null,
                    metadata_loaded_at=null
                where location_title is not null or location_address is not null or maps_url is not null
                    or metadata_loaded_at is not null
                """);
        jdbc.update("""
                update google_review_connection set total_reviews=null, overall_rating=null
                where total_reviews is not null or overall_rating is not null
                """);
        jdbc.update("delete from google_review_selection");
        Instant now = clock.instant();
        var current = cached;
        if (current != null && !current.expires().isAfter(now)) forget(current);
        forgetLocationIf(location -> !location.expires().isAfter(now));
        accessToken.updateAndGet(token -> token != null && token.reusableUntil().isAfter(now) ? token : null);
    }

    private synchronized void forget(CachedSnapshot current) {
        if (cached == current) cached = null;
    }

    void requestSync() {
        if (!configured()) throw error(HttpStatus.SERVICE_UNAVAILABLE, "Google Reviews setup is incomplete. Check the connection status.");
        Connection current = connection(false);
        if (current.credential() == null || current.location() == null || current.expired())
            throw error(HttpStatus.CONFLICT, "Connect Google and select a location before syncing.");
        enqueueSync();
    }

    private void enqueueSync() {
        if (!syncing.compareAndSet(false, true)) return;
        try {
            scheduler.schedule(this::runSync, clock.instant());
        } catch (RuntimeException failure) {
            syncing.set(false);
            throw failure;
        }
    }

    void sync() {
        if (configured() && syncing.compareAndSet(false, true)) runSync();
    }

    private void runSync() {
        locationNeedsSync.set(false);
        try {
            Connection current = connection(false);
            if (current.location() == null || current.credential() == null || current.expired()) return;
            OffsetDateTime attempted = clock.instant().atOffset(ZoneOffset.UTC);
            try {
                transactions.executeWithoutResult(tx -> {
                    // Hold the database advisory lock until the provider read and snapshot bookkeeping finish.
                    if (!Boolean.TRUE.equals(jdbc.queryForObject(
                            "select pg_try_advisory_xact_lock(483701, ?)", Boolean.class, (int) RESTAURANT))) return;
                    synchronize(current, attempted);
                });
            } catch (DataAccessException | TransactionException failure) {
                log.warn("Google review synchronization could not finish its database transaction");
                try {
                    syncError(current, attempted, "Could not record the Google review synchronization. Try again.", false);
                } catch (DataAccessException | TransactionException unavailable) {
                    log.warn("Google review synchronization failure could not be recorded");
                }
            }
        } catch (DataAccessException unavailable) {
            log.warn("Google review synchronization could not load its database configuration");
        } finally {
            syncing.set(false);
            if (locationNeedsSync.getAndSet(false) && configured()) enqueueSync();
        }
    }

    private void synchronize(Connection current, OffsetDateTime attempted) {
        try {
            var snapshot = withAccess(current, access -> {
                var reviews = google.reviews(access, current.location());
                if (locationMetadata(current) == null) refreshLocationMetadata(current, access);
                return reviews;
            });
            Instant loaded = clock.instant();
            if (!snapshot.reusableUntil().isAfter(loaded)) {
                int updated = syncError(current, attempted, "Google response cannot be cached for staff review browsing.", false);
                if (updated == 1) txAfterCommit(() -> clearSnapshot(current.generation()));
                return;
            }
            Instant localExpiry = loaded.plus(maximumSnapshotAge);
            Instant expires = snapshot.reusableUntil().isBefore(localExpiry) ? snapshot.reusableUntil() : localExpiry;
            int updated = jdbc.update("""
                    update google_review_connection set last_attempt=?,last_success=clock_timestamp(), sync_error=null,
                        total_reviews=null,overall_rating=null where restaurant_id=? and generation=? and not authorization_expired
                    """, attempted, RESTAURANT, current.generation());
            if (updated == 1) txAfterCommit(() -> cached = new CachedSnapshot(current.generation(), expires, snapshot));
        } catch (GoogleBusinessClient.Failure failure) {
            syncError(current, attempted, failure.getMessage(), failure.expired);
        } catch (java.time.format.DateTimeParseException invalidTimestamp) {
            syncError(current, attempted, "Google returned an invalid review timestamp.", false);
        } catch (ResponseStatusException changed) {
            syncError(current, attempted, "The Google connection was unavailable during synchronization.", false);
        }
    }

    private void refreshLocationMetadata(Connection current, String access) {
        try {
            var listing = google.locations(access);
            listing.locations().stream().filter(item -> item.resource().equals(current.location())).findFirst()
                    .ifPresent(location -> txAfterCommit(() -> cacheLocation(current.generation(), location, listing.reusableUntil())));
        } catch (GoogleBusinessClient.Failure ignored) {
            // Review access is independent of transient location metadata errors.
        }
    }

    private GoogleBusinessClient.Location locationMetadata(Connection connection) {
        var metadata = cachedLocation;
        return metadata != null && metadata.generation().equals(connection.generation())
                && metadata.expires().isAfter(clock.instant()) ? metadata.location() : null;
    }

    private synchronized void cacheLocation(UUID generation, GoogleBusinessClient.Location location, Instant providerDeadline) {
        Instant now = clock.instant();
        if (!providerDeadline.isAfter(now)) return;
        Instant localDeadline = now.plus(Duration.ofDays(1));
        cachedLocation = new CachedLocation(generation,
                providerDeadline.isBefore(localDeadline) ? providerDeadline : localDeadline, location);
    }

    private synchronized void forgetLocationIf(java.util.function.Predicate<CachedLocation> condition) {
        if (cachedLocation != null && condition.test(cachedLocation)) cachedLocation = null;
    }

    private void clearSnapshot(UUID generation) {
        CachedSnapshot current = cached;
        if (current != null && current.generation().equals(generation)) forget(current);
    }

    private void retireConnection(UUID generation) {
        clearSnapshot(generation);
        forgetLocationIf(location -> location.generation().equals(generation));
        accessToken.updateAndGet(token -> token != null && token.generation().equals(generation) ? null : token);
    }

    private int syncError(Connection current, OffsetDateTime attempt, String message, boolean expired) {
        int updated = jdbc.update("""
                update google_review_connection set last_attempt=?, authorization_expired=(authorization_expired or ?),sync_error=?
                where restaurant_id=? and generation=? and (last_attempt is null or last_attempt<=?)
                    and (not authorization_expired or ?)
                """, attempt, expired, message, RESTAURANT, current.generation(), attempt, expired);
        if (updated == 1 && expired) txAfterCommit(() -> retireConnection(current.generation()));
        return updated;
    }

    private static void txAfterCommit(Runnable operation) {
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCommit() { operation.run(); }
                });
    }

    Page reviews(String query, String publication, int stars, String sort, int page) {
        var snapshot = snapshot(connection(false));
        if (snapshot == null || publication.equals("featured")) return new Page(List.of(), 0, 0, false);
        String term = query.strip().toLowerCase(Locale.ROOT);
        Comparator<Review> newest = Comparator.comparing(Review::created).reversed().thenComparing(Review::id);
        Comparator<Review> order = switch (sort) {
            case "oldest" -> Comparator.comparing(Review::created).thenComparing(Review::id);
            case "highest" -> Comparator.comparingInt(Review::stars).reversed().thenComparing(newest);
            case "lowest" -> Comparator.comparingInt(Review::stars).thenComparing(newest);
            default -> newest;
        };
        var filtered = snapshot.reviews().stream().map(GoogleReviewsService::review)
                .filter(review -> stars == 0 || review.stars() == stars)
                .filter(review -> term.isEmpty() || review.reviewer().toLowerCase(Locale.ROOT).contains(term)
                        || review.comment().toLowerCase(Locale.ROOT).contains(term))
                .sorted(order).toList();
        int start = Math.min(page * 25, filtered.size());
        int end = Math.min(start + 25, filtered.size());
        return new Page(filtered.subList(start, end), filtered.size(), 0, end < filtered.size());
    }

    void publication() {
        throw error(HttpStatus.FORBIDDEN, "Google review featuring is unavailable.");
    }

    Settings settings() {
        Settings saved = connection(false).settings();
        return new Settings(false, saved.maximum(), saved.ordering());
    }

    Settings save(Settings settings) {
        if (settings.enabled()) throw error(HttpStatus.FORBIDDEN, "Public Google review display is unavailable.");
        if (!Set.of(3, 6, 9).contains(settings.maximum()) || settings.ordering() == null
                || !Set.of("NEWEST_SELECTED", "ROTATE").contains(settings.ordering()))
            throw error(HttpStatus.BAD_REQUEST, "Choose a supported review count and ordering.");
        jdbc.update("""
                update google_review_connection set homepage_enabled=false,homepage_limit=?,homepage_order=?,
                    settings_updated_at=now() where restaurant_id=?
                """, settings.maximum(), settings.ordering(), RESTAURANT);
        return settings;
    }

    PublicFeed feed() {
        return new PublicFeed(false, true, List.of());
    }

    private static Review review(GoogleBusinessClient.Review item) {
        return new Review(digest(item.id()), item.reviewer(), item.stars(), item.comment(), item.created(), item.updated(),
                item.reply(), false, null, "Google");
    }

    private GoogleBusinessClient.Snapshot snapshot(Connection connection) {
        var current = cached;
        return !configured() || current == null || connection.expired() || !current.generation().equals(connection.generation())
                || !current.expires().isAfter(clock.instant()) ? null : current.snapshot();
    }

    private void markExpired(Connection connection, GoogleBusinessClient.Failure failure) {
        if (!failure.expired) return;
        int updated = jdbc.update("""
                update google_review_connection set authorization_expired=true,sync_error=?
                where restaurant_id=? and generation=?
                """, failure.getMessage(), RESTAURANT, connection.generation());
        if (updated == 1) retireConnection(connection.generation());
    }

    private <T> T withAccess(Connection connection, java.util.function.Function<String, T> operation) {
        google.checkReadCooldown();
        String token = access(connection);
        try {
            return operation.apply(token);
        } catch (GoogleBusinessClient.Failure failure) {
            if (!failure.unauthorized) throw failure;
        }
        invalidateAccess(connection.generation(), token);
        // A rejected access token alone does not establish that the grant was revoked.
        String replacement = access(connection);
        try {
            return operation.apply(replacement);
        } catch (GoogleBusinessClient.Failure failure) {
            if (failure.unauthorized) invalidateAccess(connection.generation(), replacement);
            throw failure;
        }
    }

    private void invalidateAccess(UUID generation, String value) {
        accessToken.updateAndGet(token -> token != null && token.generation().equals(generation)
                && token.value().equals(value) ? null : token);
    }

    private String access(Connection requested) {
        synchronized (tokenRenewal) {
            Connection current = connection(false);
            if (!configured() || current.credential() == null || current.expired()
                    || !current.generation().equals(requested.generation()))
                throw error(HttpStatus.CONFLICT, "The Google connection is unavailable or changed.");
            Instant started = clock.instant();
            AccessToken existing = accessToken.get();
            if (existing != null && existing.generation().equals(current.generation())
                    && existing.reusableUntil().isAfter(started)) return existing.value();

            String refresh;
            try {
                refresh = cipher.decrypt(CREDENTIAL, current.credential());
            } catch (IllegalStateException unreadable) {
                throw new GoogleBusinessClient.Failure("Stored Google authorization is unreadable. Check credential configuration.", false);
            }
            var token = google.refresh(refresh);
            // The provider does not normally send a new refresh token. Preserve an explicitly rotated token.
            if (token.refresh() != null && !token.refresh().isBlank() && !token.refresh().equals(refresh)) {
                // Commit the replacement independently of review pagination or snapshot persistence.
                Integer updated = credentialWrites.execute(tx -> jdbc.update("""
                        update google_review_connection set refresh_credential=?
                        where restaurant_id=? and generation=? and refresh_credential=?
                        """, cipher.encrypt(CREDENTIAL, token.refresh()), RESTAURANT, current.generation(), current.credential()));
                if (!Integer.valueOf(1).equals(updated)) throw error(HttpStatus.CONFLICT, "The Google connection changed.");
            }
            long safeLifetime = Math.min(Math.max(token.expiresIn(), 0), 3600) - 60;
            if (safeLifetime > 0) accessToken.set(new AccessToken(current.generation(), token.access(), started.plusSeconds(safeLifetime)));
            return token.access();
        }
    }

    private Connection connection(boolean lock) {
        return jdbc.queryForObject("select * from google_review_connection where restaurant_id=?"
                + (lock ? " for no key update" : ""), (rs, row) -> connection(rs, row), RESTAURANT);
    }

    private Connection connection(ResultSet rs, int row) throws SQLException {
        return new Connection(rs.getString("refresh_credential"), rs.getString("location_resource"),
                rs.getBoolean("authorization_expired"), rs.getObject("generation", UUID.class),
                instant(rs, "last_attempt"), instant(rs, "last_success"), rs.getString("sync_error"),
                new Settings(rs.getBoolean("homepage_enabled"), rs.getInt("homepage_limit"), rs.getString("homepage_order")));
    }

    private OAuthAttempt oauth(ResultSet rs, int row) throws SQLException {
        return new OAuthAttempt(rs.getString("state_hash"), rs.getObject("staff_session_id", UUID.class),
                rs.getObject("generation", UUID.class), rs.getString("verifier"), rs.getString("pending_credential"), rs.getString("error"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime date = rs.getObject(column, OffsetDateTime.class);
        return date == null ? null : date.toInstant();
    }

    private static String random() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
