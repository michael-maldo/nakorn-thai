package dev.techlabs.staffplatform.features.timekeeping;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.staffadmin.StaffAdminApi;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Read-only ADMIN attendance view, scoped to the existing verified session. */
public final class TimekeepingRepository {
  public static final class Shift {
    public String id, staffUserId, clockIn, clockOut;
    public boolean open;
    public Long version;
    public BigDecimal workedSeconds;
  }
  public static final class Snapshot {
    public String zone;
    public LocalDate date;
    public int page, size;
    public long count, open;
    public BigDecimal seconds;
    public List<Shift> shifts;
    public Map<String,String> staff;
    public List<StaffAdminApi.Account> accounts;
  }
  private final SessionManager sessions;
  public TimekeepingRepository(SessionManager sessions){this.sessions=sessions;}
  public String sessionKey(){return sessions.adminSessionKey();}
  public AutoCloseable observe(Runnable changed){return sessions.observe(changed);}
  public CompletableFuture<Snapshot> load(String key,LocalDate selected,int page){
    return sessions.authorized(key,(api,bearer)->{
      java.util.function.BooleanSupplier valid=()->key.equals(sessions.adminSessionKey());
      JsonObject availability=api.protectedJson("api/restaurant/availability","api/staff/restaurant/csrf",bearer,null,valid);
      final String zone;
      try {zone=availability.get("timezone").getAsString();ZoneId.of(zone);}
      catch(RuntimeException e){throw new IOException("Invalid restaurant timezone response.",e);}
      LocalDate date=selected==null?LocalDate.now(ZoneId.of(zone)):selected;
      Instant[] bounds=dayBounds(date,zone);
      Instant start=bounds[0], end=bounds[1];
      List<StaffAdminApi.Account> accounts=StaffAdminApi.decode(api.protectedArray("api/identity/users",bearer,valid));
      JsonObject sheet=api.protectedJson("api/staff/timekeeping/entries?from="+start+"&to="+end+"&page="+page+"&size=25",
          "api/staff/timekeeping/csrf",bearer,null,valid);
      Snapshot result=decode(sheet,accounts,zone,date);result.accounts=accounts;return result;
    });
  }
  public CompletableFuture<Boolean> openShift(String key,String staffId){
    String id=UUID.fromString(staffId).toString();
    return sessions.authorized(key,(api,bearer)->{
      JsonObject sheet=api.protectedJson("api/staff/timekeeping/entries?staffUserId="+id+"&page=0&size=1",
          "api/staff/timekeeping/csrf",bearer,null,()->key.equals(sessions.adminSessionKey()));
      try {long count=sheet.get("openShiftCount").getAsLong();if(count<0||count>1)throw new IllegalArgumentException();return count==1;}
      catch(RuntimeException invalid){throw new IOException("Invalid attendance status.",invalid);}
    });
  }
  public CompletableFuture<Void> mutate(String key,String operation,String id,JsonObject body){
    return sessions.authorized(key,(api,bearer)->{
      java.util.function.BooleanSupplier valid=()->key.equals(sessions.adminSessionKey());
      JsonObject result;
      if("correct".equals(operation))
        result=api.protectedPatch("api/staff/timekeeping/entries/"+UUID.fromString(id),
            "api/staff/timekeeping/csrf",bearer,body,valid);
      else if(Arrays.asList("clock-in","clock-out","entries").contains(operation))
        result=api.protectedPost("api/staff/timekeeping/"+operation,"api/staff/timekeeping/csrf",bearer,body,valid);
      else throw new IOException("Invalid attendance operation.");
      try{
        if(result==null||!result.has("id")||result.get("id").isJsonNull()
            ||!result.has("clockIn")||result.get("clockIn").isJsonNull())throw new IllegalArgumentException();
        UUID.fromString(result.get("id").getAsString());Instant.parse(result.get("clockIn").getAsString());
      }catch(RuntimeException invalid){throw new IOException("Invalid attendance update response.",invalid);}
      return null;
    });
  }
  public CompletableFuture<JsonObject> audit(String key,String id,int page){
    String uuid=UUID.fromString(id).toString();
    return sessions.authorized(key,(api,bearer)->{
      JsonObject result=api.protectedJson("api/staff/timekeeping/entries/"+uuid+"/audit?page="+page+"&size=25",
          "api/staff/timekeeping/csrf",bearer,null,()->key.equals(sessions.adminSessionKey()));
      try {
        if(result==null||!result.has("entries")||!result.get("entries").isJsonArray()
            ||!result.has("totalElements")||result.get("totalElements").getAsLong()<0)throw new IllegalArgumentException();
        for(JsonElement value:result.getAsJsonArray("entries")){
          JsonObject event=value.getAsJsonObject();
          if(!event.has("action")||event.get("action").isJsonNull()
              ||!event.has("occurredAt")||event.get("occurredAt").isJsonNull()
              ||!event.has("actorId")||event.get("actorId").isJsonNull())throw new IllegalArgumentException();
          event.get("action").getAsString();Instant.parse(event.get("occurredAt").getAsString());
          UUID.fromString(event.get("actorId").getAsString());
        }
      }catch(RuntimeException invalid){throw new IOException("Invalid audit response.",invalid);}
      return result;
    });
  }
  public static Instant[] dayBounds(LocalDate date,String zone){
    ZoneId z=ZoneId.of(zone);
    return new Instant[]{date.atStartOfDay(z).toInstant(),date.plusDays(1).atStartOfDay(z).toInstant()};
  }
  public static Snapshot decode(JsonObject sheet,List<StaffAdminApi.Account> accounts,String zone,LocalDate date)throws IOException {
    try{
      ZoneId.of(zone);Snapshot result=new Snapshot();result.zone=zone;result.date=date;
      result.page=sheet.get("page").getAsInt();result.size=sheet.get("size").getAsInt();
      result.count=sheet.get("totalElements").getAsLong();result.open=sheet.get("openShiftCount").getAsLong();
      result.seconds=sheet.get("completedSeconds").getAsBigDecimal();
      if(result.page<0||result.size<1||result.count<0||result.open<0||result.open>result.count||result.seconds.signum()<0)throw new IllegalArgumentException();
      result.staff=new HashMap<>();for(StaffAdminApi.Account account:accounts)result.staff.put(account.id,account.username);
      result.shifts=new ArrayList<>();
      for(JsonElement e:sheet.getAsJsonArray("entries")){
        JsonObject o=e.getAsJsonObject();Shift shift=new Gson().fromJson(o,Shift.class);
        if(shift==null||shift.id==null||shift.staffUserId==null||shift.clockIn==null||!o.has("open"))throw new IllegalArgumentException();
        UUID.fromString(shift.id);UUID.fromString(shift.staffUserId);Instant start=Instant.parse(shift.clockIn);
        if(shift.open!=(shift.clockOut==null))throw new IllegalArgumentException();
        if(!shift.open&&(shift.workedSeconds==null||shift.workedSeconds.signum()<0||!Instant.parse(shift.clockOut).isAfter(start)))throw new IllegalArgumentException();
        result.shifts.add(shift);
      }
      return result;
    }catch(RuntimeException invalid){throw new IOException("Invalid attendance response. Refresh to retry.",invalid);}
  }
}
