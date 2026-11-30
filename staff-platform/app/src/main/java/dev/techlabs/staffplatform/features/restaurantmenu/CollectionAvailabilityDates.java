package dev.techlabs.staffplatform.features.restaurantmenu;

import com.google.gson.JsonObject;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuApi.value;

/**
 * Retained UI draft for UTC collection boundaries, interpreted ONLY in the restaurant zone.
 * Never lets java.time silently move a gap forward or choose an overlap offset.
 */
final class CollectionAvailabilityDates {
  static final class Boundary {
    boolean enabled;
    LocalDateTime local;
    ZoneOffset offset;
    private final String original;
    private final Instant savedInstant;
    private Boundary(String original, ZoneId zone) {
      this.original=original;
      enabled=!original.isEmpty();
      Instant parsed=null;
      if(enabled)try{
        parsed=Instant.parse(original);
        if(zone!=null){
          ZonedDateTime saved=parsed.atZone(zone);
          local=saved.toLocalDateTime();offset=saved.getOffset();
        }
      }catch(DateTimeException invalid){parsed=null;}
      savedInstant=parsed;
    }
    List<ZoneOffset> offsets(ZoneId zone){
      return zone==null||local==null?Collections.emptyList():zone.getRules().getValidOffsets(local);
    }
    String error(ZoneId zone){
      if(!enabled)return null;
      if(zone==null)return "Restaurant timezone is unavailable. Reload before setting availability dates.";
      if(local==null)return "Saved availability date could not be read. Reload, or unset and choose a new date.";
      List<ZoneOffset> valid=offsets(zone);
      if(valid.isEmpty())return "This local time does not exist because clocks move forward. Choose another time.";
      if(offset==null||!valid.contains(offset))return "This local time occurs twice. Choose the intended UTC offset below.";
      return null;
    }
    String utc(ZoneId zone){
      String error=error(zone);if(error!=null)throw new IllegalArgumentException(error);
      if(!enabled)return "";
      // Preserve the loaded representation AND nanoseconds if the instant is unchanged.
      Instant instant=local.toInstant(offset);
      return instant.equals(savedInstant)?original:instant.toString();
    }
  }
  final String timezone;
  final ZoneId zone;
  private final Map<String,Boundary> boundaries=new LinkedHashMap<>();
  CollectionAvailabilityDates(JsonObject draft,String restaurantTimezone){
    timezone=restaurantTimezone;ZoneId parsed;
    try{parsed=ZoneId.of(restaurantTimezone);}catch(DateTimeException invalid){parsed=null;}
    zone=parsed;
    boundaries.put("startsAt",new Boundary(value(draft,"startsAt"),zone));
    boundaries.put("endsAt",new Boundary(value(draft,"endsAt"),zone));
  }
  Boundary get(String field){
    Boundary boundary=boundaries.get(field);
    if(boundary==null)throw new IllegalArgumentException("Unknown availability boundary.");
    return boundary;
  }
  void enabled(String field,boolean enabled){
    Boundary b=get(field);b.enabled=enabled;
    if(enabled&&b.local==null&&zone!=null){
      b.local=LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES);resolve(b);
    }
  }
  void date(String field,LocalDate date){Boundary b=get(field);edit(b,b.local.with(date));}
  void time(String field,int hour,int minute){
    Boundary b=get(field);
    // Native time pickers edit hours/minutes; retain existing seconds and nanos.
    edit(b,b.local.withHour(hour).withMinute(minute));
  }
  private void edit(Boundary b,LocalDateTime local){
    if(local.equals(b.local))return;
    b.local=local;resolve(b);
  }
  private void resolve(Boundary b){
    List<ZoneOffset> valid=b.offsets(zone);b.offset=valid.size()==1?valid.get(0):null;
  }
  void offset(String field,ZoneOffset offset){
    Boundary b=get(field);
    if(b.offsets(zone).contains(offset))b.offset=offset;
  }
  Map<String,String> errors(){
    Map<String,String> errors=new LinkedHashMap<>();
    for(Map.Entry<String,Boundary> e:boundaries.entrySet()){
      String error=e.getValue().error(zone);if(error!=null)errors.put(e.getKey(),error);
    }
    if(errors.isEmpty()&&get("startsAt").enabled&&get("endsAt").enabled
        &&!Instant.parse(get("startsAt").utc(zone)).isBefore(Instant.parse(get("endsAt").utc(zone))))
      errors.put("endsAt","End must be later than start. Start is inclusive; end is exclusive.");
    return errors;
  }
  boolean dirty(){
    for(Boundary b:boundaries.values()){
      if(b.error(zone)!=null)return true;
      if(!b.utc(zone).equals(b.original))return true;
    }
    return false;
  }
  void apply(JsonObject draft){
    Map<String,String> errors=errors();
    if(!errors.isEmpty())throw new IllegalArgumentException(errors.values().iterator().next());
    for(Map.Entry<String,Boundary> e:boundaries.entrySet())draft.addProperty(e.getKey(),e.getValue().utc(zone));
  }
}
