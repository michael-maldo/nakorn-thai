package dev.techlabs.staffplatform.features.restaurantscheduling;

import com.google.gson.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Session-bound transport for independent restaurant calendar definitions. */
public interface HolidayRepository {
  String sessionKey();
  AutoCloseable observeSession(Runnable listener);
  CompletableFuture<List<Holiday>> load(String key);
  CompletableFuture<List<Holiday>> mutate(String key, String method, String id, Long version, JsonObject body);

  final class Holiday {
    public final String id, name, notes, recurrence;
    public final LocalDate start, end;
    public final boolean active;
    public final long version;
    public final BigDecimal surchargePercentage;
    public Holiday(String id, String name, LocalDate start, LocalDate end, String recurrence,
        String notes, boolean active, long version) {
      this(id, name, start, end, recurrence, notes, active, version, new BigDecimal("0.00"));
    }
    public Holiday(String id, String name, LocalDate start, LocalDate end, String recurrence,
        String notes, boolean active, long version, BigDecimal surchargePercentage) {
      this.id = id; this.name = name; this.start = start; this.end = end; this.recurrence = recurrence;
      this.notes = notes; this.active = active; this.version = version;
      this.surchargePercentage = surchargePercentage;
    }
  }

  static JsonObject body(String name, String start, String end, String recurrence, String notes,
      boolean active, Long version) {
    return body(name, start, end, recurrence, notes, active, version, "0.00");
  }
  static BigDecimal percentage(String value) {
    if (value == null || !value.matches("[0-9]+(\\.[0-9]{1,2})?"))
      throw new IllegalArgumentException("Enter a percentage from 0 to 100 with at most two decimal places.");
    BigDecimal amount = new BigDecimal(value);
    if (amount.compareTo(new BigDecimal("100.00")) > 0)
      throw new IllegalArgumentException("Enter a percentage from 0 to 100 with at most two decimal places.");
    return amount.setScale(2);
  }
  static JsonObject body(String name, String start, String end, String recurrence, String notes,
      boolean active, Long version, String surcharge) {
    BigDecimal amount = percentage(surcharge);
    name = name == null ? "" : name.trim();
    notes = notes == null ? "" : notes.trim();
    if (name.isEmpty() || name.length() > 120 || notes.length() > 500)
      throw new IllegalArgumentException("Enter a name (up to 120 characters) and notes of at most 500 characters.");
    LocalDate first, last;
    try { first = LocalDate.parse(start); last = LocalDate.parse(end); }
    catch (RuntimeException invalid) { throw new IllegalArgumentException("Choose valid start and end dates."); }
    if (first.getYear() < 1 || last.getYear() > 9999 || last.isBefore(first))
      throw new IllegalArgumentException("The end date must be on or after the start date.");
    if (!"ONE_TIME".equals(recurrence) && !"ANNUAL".equals(recurrence))
      throw new IllegalArgumentException("Choose a recurrence.");
    if ("ANNUAL".equals(recurrence) && !(last.getYear() == first.getYear()
        || last.getYear() == first.getYear() + 1 && MonthDay.from(last).isBefore(MonthDay.from(first))))
      throw new IllegalArgumentException("Annual ranges must be shorter than one calendar cycle.");
    JsonObject result = new JsonObject();
    result.addProperty("name", name); result.addProperty("startDate", first.toString());
    result.addProperty("endDate", last.toString()); result.addProperty("recurrence", recurrence);
    result.addProperty("notes", notes); result.addProperty("active", active);
    result.addProperty("surchargePercentage", amount);
    if (version != null) result.addProperty("version", version);
    return result;
  }

  static List<Holiday> decode(JsonObject json) throws IOException {
    try {
      List<Holiday> result = new ArrayList<>();
      for (JsonElement element : json.getAsJsonArray("holidays")) {
        JsonObject row = element.getAsJsonObject();
        String id = RestaurantSchedulingApi.uuid(row.get("id").getAsString());
        String name = row.get("name").getAsString();
        LocalDate start = LocalDate.parse(row.get("startDate").getAsString());
        LocalDate end = LocalDate.parse(row.get("endDate").getAsString());
        String recurrence = row.get("recurrence").getAsString();
        String notes = row.has("notes") && !row.get("notes").isJsonNull() ? row.get("notes").getAsString() : "";
        boolean active = row.get("active").getAsBoolean();
        long version = row.get("version").getAsLong();
        if (version < 0) throw new IllegalArgumentException();
        body(name, start.toString(), end.toString(), recurrence, notes, active, version);
        BigDecimal surcharge = row.has("surchargePercentage") && !row.get("surchargePercentage").isJsonNull()
            ? percentage(row.get("surchargePercentage").getAsString()) : new BigDecimal("0.00");
        result.add(new Holiday(id, name, start, end, recurrence, notes, active, version, surcharge));
      }
      return Collections.unmodifiableList(result);
    } catch (RuntimeException failure) { throw new IOException("Invalid holiday definitions response.", failure); }
  }

  final class Backend implements HolidayRepository {
    private static final String PATH = RestaurantSchedulingApi.PATH + "/holidays";
    private final SessionManager sessions;
    public Backend(SessionManager sessions) { this.sessions = sessions; }
    public String sessionKey() { return sessions.adminSessionKey(); }
    public AutoCloseable observeSession(Runnable listener) { return sessions.observe(listener); }
    public CompletableFuture<List<Holiday>> load(String key) {
      return sessions.authorized(key, (api, bearer) -> decode(api.protectedJson(PATH,
          RestaurantSchedulingApi.CSRF, bearer, null, () -> key.equals(sessions.adminSessionKey()))));
    }
    public CompletableFuture<List<Holiday>> mutate(String key, String method, String id, Long version, JsonObject body) {
      return sessions.authorized(key, (api, bearer) -> {
        java.util.function.BooleanSupplier allowed = () -> key.equals(sessions.adminSessionKey());
        String path = PATH + (id == null ? "" : "/" + RestaurantSchedulingApi.uuid(id));
        if ("POST".equals(method) && id == null) api.protectedPost(path, RestaurantSchedulingApi.CSRF, bearer, body, allowed);
        else if ("PUT".equals(method) && id != null) api.protectedJson(path, RestaurantSchedulingApi.CSRF, bearer, body, allowed);
        else if ("DELETE".equals(method) && id != null && version != null && version >= 0)
          api.protectedDelete(path + "?version=" + version, RestaurantSchedulingApi.CSRF, bearer, allowed);
        else throw new IllegalArgumentException("Invalid holiday operation.");
        if (!allowed.getAsBoolean()) throw new ApiFailure(401, "Session changed.");
        try {
          return decode(api.protectedJson(PATH, RestaurantSchedulingApi.CSRF, bearer, null, allowed));
        } catch (ApiFailure failure) {
          if (failure.status == 401 || failure.status == 403) throw failure;
          throw new IOException("Holiday was changed but the authoritative reload failed.", failure);
        }
      });
    }
  }
}
