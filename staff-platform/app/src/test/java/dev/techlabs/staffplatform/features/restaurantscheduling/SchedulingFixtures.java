package dev.techlabs.staffplatform.features.restaurantscheduling;
import com.google.gson.*;
public final class SchedulingFixtures {
  public static final String WINDOW = "00000000-0000-0000-0000-000000000001";
  public static final String CLOSURE = "00000000-0000-0000-0000-000000000002";
  public static JsonObject response() {
    return JsonParser.parseString("{\"settings\":{\"timezone\":\"Australia/Melbourne\",\"version\":3},"
        + "\"hours\":[{\"id\":\"" + WINDOW + "\",\"dayOfWeek\":1,\"opensAt\":\"09:00:07\","
        + "\"closesAt\":\"00:00:03\",\"active\":true,\"displayOrder\":0,\"version\":4}],"
        + "\"closedDates\":[{\"id\":\"" + CLOSURE + "\",\"closedDate\":\"2026-10-04\",\"reason\":null,\"version\":5}]}").getAsJsonObject();
  }
  public static RestaurantSchedulingApi.Snapshot snapshot() {
    try { return RestaurantSchedulingApi.decode(response()); } catch(java.io.IOException e) { throw new AssertionError(e); }
  }
}
