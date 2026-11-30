package dev.techlabs.staffplatform.features.timekeeping;

import com.google.gson.*;
import java.time.*;
import java.util.UUID;

/** Explicit offsets prevent silent interpretation of daylight-saving overlaps and gaps. */
public final class TimekeepingCommand {
  private TimekeepingCommand(){}
  public static String timestamp(String input,String zone){
    final OffsetDateTime value;
    try{value=OffsetDateTime.parse(input.trim());}
    catch(RuntimeException e){throw new IllegalArgumentException("Use an ISO date and time with offset, e.g. 2026-10-18T09:00:00+11:00.");}
    if(!ZoneId.of(zone).getRules().getValidOffsets(value.toLocalDateTime()).contains(value.getOffset()))
      throw new IllegalArgumentException("That date, time and offset do not exist in "+zone+".");
    if(value.getYear()<1||value.getYear()>9999||value.getNano()%1000!=0)
      throw new IllegalArgumentException("Use years 0001–9999 and at most six fractional digits.");
    return value.toInstant().toString();
  }
  public static JsonObject live(String staff){
    JsonObject body=new JsonObject();body.addProperty("staffUserId",UUID.fromString(staff).toString());return body;
  }
  public static JsonObject entry(TimekeepingRepository.Shift shift,String staff,String in,String out,String reason,String zone){
    if(reason==null||reason.isBlank()||reason.length()>1000)throw new IllegalArgumentException("Enter an audit reason of 1–1000 characters.");
    String start=timestamp(in,zone);String end=out==null||out.isBlank()?null:timestamp(out,zone);
    if(shift==null&&end==null)throw new IllegalArgumentException("Manual entries require a clock-out time.");
    if(end!=null&&!Instant.parse(end).isAfter(Instant.parse(start)))throw new IllegalArgumentException("Clock-out must be after clock-in.");
    JsonObject body=new JsonObject();
    if(shift==null)body.addProperty("staffUserId",UUID.fromString(staff).toString());
    else {if(shift.version==null||shift.version<0)throw new IllegalArgumentException("Refresh this record before correcting it.");body.addProperty("version",shift.version);}
    body.addProperty("clockIn",start);if(end==null)body.add("clockOut",JsonNull.INSTANCE);else body.addProperty("clockOut",end);
    body.addProperty("reason",reason.trim());return body;
  }
}
