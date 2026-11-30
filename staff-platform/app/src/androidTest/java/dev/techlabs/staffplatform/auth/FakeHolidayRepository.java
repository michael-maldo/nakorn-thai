package dev.techlabs.staffplatform.auth;

import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.features.restaurantscheduling.HolidayRepository;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Local test server; never contacts the restaurant backend. */
public final class FakeHolidayRepository implements HolidayRepository {
  public static final String ID = "00000000-0000-0000-0000-000000000099";
  private final SessionManager sessions;
  private final List<Holiday> data = new ArrayList<>();
  public int reads, writes;
  public String method;
  public boolean failLoad, failSave;
  public FakeHolidayRepository(SessionManager sessions) {
    this.sessions = sessions;
    data.add(new Holiday(ID, "Christmas", LocalDate.parse("2026-12-25"),
        LocalDate.parse("2026-12-25"), "ANNUAL", "", true, 0));
  }
  public String sessionKey() { return sessions.adminSessionKey(); }
  public AutoCloseable observeSession(Runnable listener) { return sessions.observe(listener); }
  private CompletableFuture<List<Holiday>> response(String key, boolean fail) {
    CompletableFuture<List<Holiday>> future = new CompletableFuture<>();
    if (fail || key == null || !key.equals(sessionKey())) future.completeExceptionally(new IOException("Fixture failure"));
    else future.complete(new ArrayList<>(data));
    return future;
  }
  public CompletableFuture<List<Holiday>> load(String key) { reads++; return response(key, failLoad); }
  public CompletableFuture<List<Holiday>> mutate(String key, String method, String id, Long version, JsonObject body) {
    writes++; this.method = method;
    if (failSave || key == null || !key.equals(sessionKey())) return response(key, true);
    data.removeIf(item -> item.id.equals(id));
    if (!method.equals("DELETE")) data.add(new Holiday(id == null ? UUID.randomUUID().toString() : id,
        body.get("name").getAsString(), LocalDate.parse(body.get("startDate").getAsString()),
        LocalDate.parse(body.get("endDate").getAsString()), body.get("recurrence").getAsString(),
        body.get("notes").getAsString(), body.get("active").getAsBoolean(), version == null ? 0 : version + 1,
        body.get("surchargePercentage").getAsBigDecimal()));
    return response(key, false);
  }
}
