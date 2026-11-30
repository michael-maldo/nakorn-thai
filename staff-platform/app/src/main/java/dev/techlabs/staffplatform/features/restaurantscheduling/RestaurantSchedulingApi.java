package dev.techlabs.staffplatform.features.restaurantscheduling;

import com.google.gson.*;
import java.io.IOException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Restaurant-local values remain local: no device timezone or instant conversion. */
public final class RestaurantSchedulingApi {
  public static final String PATH = "api/staff/restaurant";
  public static final String CSRF = PATH + "/csrf";
  public static final class Window {
    public final String id;
    public final int dayOfWeek, displayOrder;
    public final LocalTime opensAt, closesAt;
    public final boolean active;
    public final long version;
    public Window(String id, int day, LocalTime opens, LocalTime closes, boolean active, int order, long version) {
      this.id = id; dayOfWeek = day; opensAt = opens; closesAt = closes;
      this.active = active; displayOrder = order; this.version = version;
    }
    public boolean overnight() { return closesAt.isBefore(opensAt); }
  }
  public static final class Closure {
    public final String id, reason;
    public final LocalDate closedDate;
    public final long version;
    public Closure(String id, LocalDate date, String reason, long version) {
      this.id = id; closedDate = date; this.reason = reason; this.version = version;
    }
  }
  public static final class Snapshot {
    public final String timezone;
    public final long version;
    public final List<Window> hours;
    public final List<Closure> closedDates;
    public Snapshot(String timezone, long version, List<Window> hours, List<Closure> closures) {
      this.timezone = timezone; this.version = version;
      this.hours = Collections.unmodifiableList(new ArrayList<>(hours));
      closedDates = Collections.unmodifiableList(new ArrayList<>(closures));
    }
  }
  public static Snapshot decode(JsonObject json) throws IOException {
    try {
      JsonObject settings = json.getAsJsonObject("settings");
      String zone = settings.get("timezone").getAsString();
      ZoneId.of(zone);
      List<Window> hours = new ArrayList<>();
      for (JsonElement e : json.getAsJsonArray("hours")) {
        JsonObject row = e.getAsJsonObject();
        Window w = new Window(uuid(row.get("id").getAsString()), row.get("dayOfWeek").getAsInt(),
            LocalTime.parse(row.get("opensAt").getAsString()), LocalTime.parse(row.get("closesAt").getAsString()),
            row.get("active").getAsBoolean(), row.get("displayOrder").getAsInt(), version(row));
        windowBody(w); hours.add(w);
      }
      List<Closure> dates = new ArrayList<>();
      for (JsonElement e : json.getAsJsonArray("closedDates")) {
        JsonObject row = e.getAsJsonObject();
        Closure c = new Closure(uuid(row.get("id").getAsString()), LocalDate.parse(row.get("closedDate").getAsString()),
            row.has("reason") && !row.get("reason").isJsonNull() ? row.get("reason").getAsString() : "", version(row));
        closureBody(c); dates.add(c);
      }
      return new Snapshot(zone, version(settings), hours, dates);
    } catch (RuntimeException failure) { throw new IOException("Incomplete restaurant schedule response.", failure); }
  }
  private static long version(JsonObject row) {
    long version = row.get("version").getAsLong();
    if (version < 0) throw new IllegalArgumentException("Invalid version.");
    return version;
  }
  public static JsonObject timezoneBody(String timezone, long version) {
    if (timezone == null || timezone.length() > 64 || !ZoneId.getAvailableZoneIds().contains(timezone))
      throw new IllegalArgumentException("Choose a valid IANA timezone.");
    JsonObject body = new JsonObject(); body.addProperty("timezone", timezone);
    body.addProperty("version", version); return body;
  }
  public static JsonObject windowBody(Window w) {
    if (w.dayOfWeek < 1 || w.dayOfWeek > 7 || w.displayOrder < 0 || w.opensAt == null || w.closesAt == null
        || w.opensAt.equals(w.closesAt) || w.opensAt.getNano() != 0 || w.closesAt.getNano() != 0)
      throw new IllegalArgumentException("Choose a weekday, different opening/closing times in whole seconds, and a non-negative display order.");
    JsonObject body = new JsonObject();
    body.addProperty("dayOfWeek", w.dayOfWeek);
    body.addProperty("opensAt", w.opensAt.format(DateTimeFormatter.ISO_LOCAL_TIME));
    body.addProperty("closesAt", w.closesAt.format(DateTimeFormatter.ISO_LOCAL_TIME));
    body.addProperty("active", w.active); body.addProperty("displayOrder", w.displayOrder);
    if (w.id != null) body.addProperty("version", w.version);
    return body;
  }
  public static JsonObject closureBody(Closure c) {
    if (c.closedDate == null || c.reason == null || c.reason.length() > 500)
      throw new IllegalArgumentException("Choose a local date and a reason of at most 500 characters.");
    JsonObject body = new JsonObject(); body.addProperty("closedDate", c.closedDate.toString());
    body.addProperty("reason", c.reason);
    if (c.id != null) body.addProperty("version", c.version);
    return body;
  }
  public static String uuid(String id) { return UUID.fromString(id).toString(); }
  private RestaurantSchedulingApi() {}
}
