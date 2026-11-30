package dev.techlabs.staffplatform.features.reservations;

import com.google.gson.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class ReservationRepository {
  private final SessionManager sessions;
  private final Gson gson = new Gson();
  public ReservationRepository(SessionManager sessions) { this.sessions=sessions; }
  public String key() { return sessions.adminSessionKey(); }
  public AutoCloseable observe(Runnable listener) { return sessions.observe(listener); }
  public CompletableFuture<String> timezone(String key) {
    return sessions.authorized(key,(api,bearer)->{
      JsonObject data=api.protectedJson("api/restaurant/availability","api/reservations/csrf",bearer,null,()->key.equals(sessions.adminSessionKey()));
      try { String zone=data.get("timezone").getAsString(); ZoneId.of(zone); return zone; }
      catch(RuntimeException error) { throw new IOException("Invalid restaurant availability response.",error); }
    });
  }
  public CompletableFuture<List<Reservation>> load(String key,LocalDate date) {
    return sessions.authorized(key,(api,bearer)->{
      JsonArray data=api.protectedArray("api/staff/reservations?date="+date,bearer,()->key.equals(sessions.adminSessionKey()));
      try {
        if(data==null)throw new IllegalArgumentException();
        List<Reservation> result=new ArrayList<>(); Set<String> ids=new HashSet<>();
        for(JsonElement element:data) {
          JsonObject obj=element.getAsJsonObject();
          if(!obj.has("version") || obj.get("version").isJsonNull())throw new IllegalArgumentException();
          Reservation row=gson.fromJson(obj,Reservation.class);row.validate();
          if(!ids.add(row.id) || !LocalDateTime.parse(row.requestedAt).toLocalDate().equals(date))
            throw new IllegalArgumentException();
          result.add(row);
        }
        return Collections.unmodifiableList(result);
      } catch(RuntimeException error) { throw new IOException("Invalid bookings response.",error); }
    });
  }
  public CompletableFuture<Void> update(String key,Reservation row,String status,String note) {
    if(!row.actions().contains(status) || note==null || note.length()>500)
      throw new IllegalArgumentException("Invalid booking update.");
    JsonObject body=new JsonObject();body.addProperty("version",row.version);
    body.addProperty("status",status);body.addProperty("staffNote",note);
    return sessions.authorized(key,(api,bearer)->{
      api.protectedPatch("api/staff/reservations/"+row.id,"api/reservations/csrf",bearer,body,()->key.equals(sessions.adminSessionKey()));
      return null;
    });
  }
}
