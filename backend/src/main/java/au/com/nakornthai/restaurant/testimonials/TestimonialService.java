package au.com.nakornthai.restaurant.testimonials;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TestimonialService {
    private static final short RESTAURANT = 1;
    private static final String DIRECT = "DIRECT_CUSTOMER";
    private static final java.util.regex.Pattern PRIVATE_CONTACT = java.util.regex.Pattern.compile(
            "[^\\s@]+@[^\\s@]+\\.[^\\s@]+|(?<![0-9])(?:[+]?\\d[ .()\\-]*){8,}(?![0-9])");
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ZoneId zone;

    public record Create(@NotNull @Pattern(regexp = "DIRECT_CUSTOMER") String source,
                         @NotBlank @Size(max = 1500) String wording,
                         @NotBlank @Size(max = 80) String displayName,
                         @NotNull @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]{0,79}") String permissionReference,
                         @NotNull LocalDate permissionGrantedOn, @NotNull LocalDate permissionUntil,
                         boolean directCustomer, boolean publicationPermission) {}
    public record Settings(boolean enabled, int maximum, String ordering, long version) {}
    public record Entry(UUID id, String wording, String displayName, String source, String permissionReference,
                        LocalDate permissionGrantedOn, LocalDate permissionUntil, String permissionStatus, boolean selected) {}
    public record Card(UUID id, String wording, String displayName, String source) {}
    public record Feed(boolean enabled, List<Card> testimonials) {}
    public record Workspace(Settings settings, List<Entry> entries, List<Card> preview) {}

    TestimonialService(JdbcTemplate jdbc, Clock clock,
                       @Value("${nakorn.restaurant-time-zone:Australia/Melbourne}") String timezone) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = ZoneId.of(timezone);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Workspace workspace() {
        return readWorkspace();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Feed feed() {
        Settings settings = settings(false);
        return new Feed(settings.enabled(), settings.enabled() ? collection(settings, today()) : List.of());
    }

    @Transactional
    public Workspace create(Create input, String actor) {
        settings(true);
        LocalDate today = today();
        if (!DIRECT.equals(input.source()) || !input.directCustomer() || !input.publicationPermission()
                || input.permissionGrantedOn().isAfter(today) || input.permissionUntil().isBefore(today)
                || input.permissionUntil().isAfter(input.permissionGrantedOn().plusYears(2)))
            throw error(HttpStatus.BAD_REQUEST, "Record current permission from the customer for the exact website wording and name.");
        if (PRIVATE_CONTACT.matcher(input.wording()).find() || PRIVATE_CONTACT.matcher(input.displayName()).find()
                || input.wording().indexOf(0) >= 0 || input.displayName().indexOf(0) >= 0)
            throw error(HttpStatus.BAD_REQUEST, "Use approved public wording and a public name without contact details.");
        if (jdbc.queryForObject("select count(*) from customer_testimonial where restaurant_id=?", Integer.class, RESTAURANT) >= 100)
            throw error(HttpStatus.CONFLICT, "Delete records you no longer need before adding a testimonial.");
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into customer_testimonial(id,restaurant_id,source,wording,display_name,permission_reference,
                    permission_granted_on,permission_until,created_at)
                values (?,?,?,?,?,?,?,?,?)
                """, id, RESTAURANT, DIRECT, input.wording(), input.displayName(), input.permissionReference(),
                input.permissionGrantedOn(), input.permissionUntil(), now());
        audit(id, "CREATED", actor, null);
        return readWorkspace();
    }

    @Transactional
    public Workspace select(UUID id, boolean selected, String actor) {
        settings(true);
        Entry entry = entry(id);
        if (selected && !entry.permissionStatus().equals("ELIGIBLE"))
            throw error(HttpStatus.CONFLICT, "This testimonial has no current publication permission.");
        if (entry.selected() != selected) {
            jdbc.update("update customer_testimonial set selected_at=? where restaurant_id=? and id=?",
                    selected ? now() : null, RESTAURANT, id);
            audit(id, selected ? "SELECTED" : "DESELECTED", actor, null);
        }
        return readWorkspace();
    }

    @Transactional
    public Workspace withdraw(UUID id, String actor) {
        settings(true);
        if (!entry(id).permissionStatus().equals("WITHDRAWN")) {
            jdbc.update("""
                    update customer_testimonial set withdrawn_at=?,selected_at=null
                    where restaurant_id=? and id=?
                    """, now(), RESTAURANT, id);
            audit(id, "WITHDRAWN", actor, null);
        }
        return readWorkspace();
    }

    @Transactional
    public Workspace delete(UUID id, String actor) {
        settings(true);
        entry(id);
        jdbc.update("delete from customer_testimonial where restaurant_id=? and id=?", RESTAURANT, id);
        audit(id, "DELETED", actor, null);
        return readWorkspace();
    }

    @Transactional
    public Workspace save(Settings request, String actor) {
        Settings current = settings(true);
        if (request.version() != current.version())
            throw error(HttpStatus.CONFLICT, "Homepage settings changed. Reload and try again.");
        if (!Set.of(3, 6, 9).contains(request.maximum()) || request.ordering() == null
                || !Set.of("NEWEST_SELECTED", "ROTATE").contains(request.ordering()))
            throw error(HttpStatus.BAD_REQUEST, "Choose a supported count and order.");
        jdbc.update("""
                update testimonial_settings set enabled=?,maximum=?,ordering=?,version=version+1 where restaurant_id=?
                """, request.enabled(), request.maximum(), request.ordering(), RESTAURANT);
        audit(null, "SETTINGS", actor, request);
        return readWorkspace();
    }

    @Scheduled(cron = "0 15 4 * * *", zone = "${nakorn.restaurant-time-zone:Australia/Melbourne}")
    @Transactional
    public void purge() {
        settings(true);
        var ids = jdbc.queryForList("""
                delete from customer_testimonial
                where restaurant_id=? and (permission_until<=? or withdrawn_at<=?)
                returning id
                """, UUID.class, RESTAURANT, today().minusDays(30),
                clock.instant().atZone(zone).minusDays(30).toOffsetDateTime());
        ids.forEach(id -> audit(id, "EXPIRED_PURGED", "system", null));
        jdbc.update("delete from testimonial_audit where restaurant_id=? and occurred_at<?",
                RESTAURANT, clock.instant().atZone(zone).minusYears(1).toOffsetDateTime());
    }

    private Workspace readWorkspace() {
        Settings settings = settings(false);
        LocalDate day = today();
        List<Entry> entries = jdbc.query("""
                select * from customer_testimonial where restaurant_id=? order by created_at desc,id
                """, (rs, row) -> mapEntry(rs, day), RESTAURANT);
        return new Workspace(settings, entries, collection(settings, day));
    }

    private Entry entry(UUID id) {
        LocalDate day = today();
        return jdbc.query("select * from customer_testimonial where restaurant_id=? and id=?",
                        (rs, row) -> mapEntry(rs, day), RESTAURANT, id).stream().findFirst()
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Testimonial unavailable."));
    }

    private Entry mapEntry(ResultSet row, LocalDate day) throws SQLException {
        LocalDate until = row.getObject("permission_until", LocalDate.class);
        LocalDate granted = row.getObject("permission_granted_on", LocalDate.class);
        String status = row.getObject("withdrawn_at") != null ? "WITHDRAWN"
                : granted.isAfter(day) || until.isBefore(day) || !DIRECT.equals(row.getString("source")) ? "INELIGIBLE"
                : "ELIGIBLE";
        return new Entry(row.getObject("id", UUID.class), row.getString("wording"), row.getString("display_name"),
                row.getString("source"), row.getString("permission_reference"), granted, until, status,
                row.getObject("selected_at") != null);
    }

    private List<Card> collection(Settings settings, LocalDate day) {
        List<Card> cards = jdbc.query("""
                select id,wording,display_name,source from customer_testimonial
                where restaurant_id=? and source='DIRECT_CUSTOMER' and selected_at is not null
                    and withdrawn_at is null and permission_granted_on<=? and permission_until>=?
                order by selected_at desc,id
                """, (rs, row) -> new Card(rs.getObject("id", UUID.class), rs.getString("wording"),
                rs.getString("display_name"), rs.getString("source")), RESTAURANT, day, day);
        var ordered = new ArrayList<>(cards);
        if (settings.ordering().equals("ROTATE") && ordered.size() > 1)
            Collections.rotate(ordered, -Math.floorMod(day.toEpochDay(), ordered.size()));
        return ordered.stream().limit(settings.maximum()).toList();
    }

    private Settings settings(boolean lock) {
        return jdbc.queryForObject("select * from testimonial_settings where restaurant_id=?" + (lock ? " for update" : ""),
                (rs, row) -> new Settings(rs.getBoolean("enabled"), rs.getInt("maximum"), rs.getString("ordering"), rs.getLong("version")),
                RESTAURANT);
    }

    private void audit(UUID id, String action, String actor, Settings settings) {
        jdbc.update("""
                insert into testimonial_audit(restaurant_id,testimonial_id,action,actor,occurred_at,enabled,maximum,ordering)
                values (?,?,?,?,?,?,?,?)
                """, RESTAURANT, id, action, actor, now(), settings == null ? null : settings.enabled(),
                settings == null ? null : settings.maximum(), settings == null ? null : settings.ordering());
    }

    private LocalDate today() { return LocalDate.ofInstant(clock.instant(), zone); }
    private java.time.OffsetDateTime now() { return clock.instant().atOffset(ZoneOffset.UTC); }
    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
