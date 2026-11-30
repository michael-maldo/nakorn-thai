package dev.techlabs.staffplatform.features.businesssettings;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;

/** Only SETTINGS fields enter the Android form; integration credentials are never mapped. */
public final class BusinessSettingsApi {
  public static final String PATH = "api/staff/restaurant/configuration";
  public static final String CSRF = "api/staff/restaurant/csrf";
  public static final String[][] GROUPS = {
    {"businessWebsiteUrl"}, {"orderingEnabled"}, {"reservationsEnabled"},
    {"orderPhoneRequired", "reservationPhoneRequired"},
    {"orderSms", "orderEmail", "staffOrderEmail", "staffOrderEmailAddress"},
    {"reservationSms", "reservationEmail", "staffReservationEmail", "staffReservationEmailAddress"},
    {"paypalEnabled", "payidEnabled", "payAtRestaurantEnabled"}
  };
  public static final List<String> KEYS;
  static {
    List<String> keys = new ArrayList<>();
    for (String[] group : GROUPS) Collections.addAll(keys, group);
    KEYS = Collections.unmodifiableList(keys);
  }
  public static boolean text(String key) {
    return key.equals("businessWebsiteUrl") || key.endsWith("EmailAddress");
  }
  public static final class Snapshot {
    public final long version;
    public final Map<String, String> fields;
    public Snapshot(long version, Map<String, String> fields) {
      this.version = version;
      this.fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }
  }
  public static Snapshot decode(JsonObject response) throws IOException {
    try {
      JsonObject row = response.getAsJsonObject("SETTINGS");
      long version = row.get("version").getAsLong();
      if (version < 0) throw new IllegalArgumentException();
      JsonObject fields = row.getAsJsonObject("fields");
      Map<String, String> values = new LinkedHashMap<>();
      for (String key : KEYS) {
        String value = fields.get(key).getAsString();
        if (!text(key) && !value.equals("true") && !value.equals("false"))
          throw new IllegalArgumentException();
        values.put(key, value);
      }
      return new Snapshot(version, values);
    } catch (RuntimeException invalid) { throw new IOException("Incomplete business settings response."); }
  }
  public static JsonObject update(Snapshot baseline, Map<String, String> fields) {
    JsonObject body = new JsonObject(), values = new JsonObject();
    body.addProperty("version", baseline.version);
    for (String key : KEYS) values.addProperty(key, fields.get(key));
    body.add("fields", values); // No secrets or other integration categories.
    return body;
  }
  private BusinessSettingsApi() {}
}
