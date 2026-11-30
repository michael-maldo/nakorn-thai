package dev.techlabs.staffplatform.features.restaurantmenu;

import com.google.gson.JsonObject;
import java.time.*;
import java.util.TimeZone;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuApi.value;

public class CollectionAvailabilityDatesTest {
  JsonObject draft(String start,String end){
    JsonObject d=new JsonObject();d.addProperty("startsAt",start);d.addProperty("endsAt",end);return d;
  }
  CollectionAvailabilityDates dates(String start,String end){return new CollectionAvailabilityDates(draft(start,end),"Australia/Melbourne");}
  void set(CollectionAvailabilityDates d,String field,int year,int month,int day,int hour,int minute){
    d.enabled(field,true);d.date(field,LocalDate.of(year,month,day));d.time(field,hour,minute);
  }
  @Test public void emptyRestrictionsRemainAbsent(){
    CollectionAvailabilityDates d=dates(null,null);JsonObject out=new JsonObject();d.apply(out);
    assertEquals("",value(out,"startsAt"));assertEquals("",value(out,"endsAt"));assertFalse(d.dirty());
  }
  @Test public void startOnlyIsInterpretedInRestaurantZone(){
    CollectionAvailabilityDates d=dates(null,null);set(d,"startsAt",2027,1,2,9,30);
    assertEquals("2027-01-01T22:30:00Z",d.get("startsAt").utc(d.zone));assertFalse(d.get("endsAt").enabled);
  }
  @Test public void endOnlyIsSupported(){
    CollectionAvailabilityDates d=dates(null,null);set(d,"endsAt",2027,7,2,9,30);
    assertEquals("2027-07-01T23:30:00Z",d.get("endsAt").utc(d.zone));assertTrue(d.errors().isEmpty());
  }
  @Test public void bothDatesCanSpanMidnight(){
    CollectionAvailabilityDates d=dates("2027-01-01T12:30:00Z","2027-01-01T14:30:00Z");
    assertEquals(LocalDate.of(2027,1,1),d.get("startsAt").local.toLocalDate());
    assertEquals(LocalDate.of(2027,1,2),d.get("endsAt").local.toLocalDate());assertTrue(d.errors().isEmpty());
  }
  @Test public void equalAndReversedInstantsAreRejected(){
    assertTrue(dates("2027-01-01T12:30:00Z","2027-01-01T12:30:00Z").errors().containsKey("endsAt"));
    assertTrue(dates("2027-01-01T12:30:00Z","2027-01-01T12:29:59Z").errors().containsKey("endsAt"));
  }
  @Test public void subsecondRangeIsNotRoundedToMinutes(){
    assertTrue(dates("2027-01-01T12:30:00.123456788Z","2027-01-01T12:30:00.123456789Z").errors().isEmpty());
  }
  @Test public void loadedPrecisionAndRepresentationArePreserved(){
    String original="2027-01-01T12:30:07.123456789Z";CollectionAvailabilityDates d=dates(original,null);
    assertEquals(7,d.get("startsAt").local.getSecond());assertEquals(123456789,d.get("startsAt").local.getNano());
    d.date("startsAt",d.get("startsAt").local.toLocalDate());
    d.time("startsAt",d.get("startsAt").local.getHour(),d.get("startsAt").local.getMinute());
    assertEquals(original,d.get("startsAt").utc(d.zone));assertFalse(d.dirty());
  }
  @Test public void dateAndMinuteEditsRetainSecondsAndNanos(){
    CollectionAvailabilityDates d=dates("2027-01-01T12:30:07.123456789Z",null);
    d.date("startsAt",LocalDate.of(2027,1,4));d.time("startsAt",10,5);
    assertEquals("2027-01-03T23:05:07.123456789Z",d.get("startsAt").utc(d.zone));
  }
  @Test public void disablingAndReenablingSavedDateRestoresItExactly(){
    CollectionAvailabilityDates d=dates("2027-01-01T12:30:07.123400Z",null);
    d.enabled("startsAt",false);assertEquals("",d.get("startsAt").utc(d.zone));assertTrue(d.dirty());
    d.enabled("startsAt",true);assertEquals("2027-01-01T12:30:07.123400Z",d.get("startsAt").utc(d.zone));assertFalse(d.dirty());
  }
  @Test public void unsetThenDisabledIsClean(){
    CollectionAvailabilityDates d=dates(null,null);d.enabled("startsAt",true);d.enabled("startsAt",false);assertFalse(d.dirty());
  }
  @Test public void missingOrInvalidRestaurantZoneNeverUsesDeviceZone(){
    for(String zone:new String[]{"","invalid/Zone"}){
      CollectionAvailabilityDates d=new CollectionAvailabilityDates(draft(null,null),zone);
      d.enabled("startsAt",true);assertNotNull(d.get("startsAt").error(d.zone));assertTrue(d.dirty());
    }
  }
  @Test public void deviceTimezoneDoesNotAffectConversion(){
    TimeZone old=TimeZone.getDefault();
    try{
      TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
      CollectionAvailabilityDates d=dates("2027-01-01T12:30:07.123456789Z",null);
      assertEquals(LocalDateTime.of(2027,1,1,23,30,7,123456789),d.get("startsAt").local);
    }finally{TimeZone.setDefault(old);}
  }
  @Test public void restaurantTimezoneChangeChangesDisplayWithoutChangingInstant(){
    String instant="2027-01-01T12:30:07.123456789Z";
    CollectionAvailabilityDates melbourne=dates(instant,null);
    CollectionAvailabilityDates perth=new CollectionAvailabilityDates(draft(instant,null),"Australia/Perth");
    assertNotEquals(melbourne.get("startsAt").local,perth.get("startsAt").local);
    assertEquals(instant,perth.get("startsAt").utc(perth.zone));assertFalse(perth.dirty());
  }
  @Test public void springGapIsRejectedWithoutSilentlyShiftingTime(){
    CollectionAvailabilityDates d=dates("2026-10-02T16:30:00Z",null);
    d.date("startsAt",LocalDate.of(2026,10,4)); // Melbourne 02:30 does not exist.
    assertEquals(LocalTime.of(2,30),d.get("startsAt").local.toLocalTime());
    assertTrue(d.get("startsAt").offsets(d.zone).isEmpty());assertTrue(d.errors().get("startsAt").contains("does not exist"));
    try{d.apply(new JsonObject());fail();}catch(IllegalArgumentException expected){}
  }
  @Test public void autumnOverlapRequiresExplicitOffsetChoice(){
    CollectionAvailabilityDates d=dates("2026-04-03T15:30:00Z",null); // Apr 4, 02:30
    d.date("startsAt",LocalDate.of(2026,4,5));
    assertEquals(2,d.get("startsAt").offsets(d.zone).size());assertTrue(d.errors().get("startsAt").contains("occurs twice"));
    d.offset("startsAt",ZoneOffset.ofHours(11));assertEquals("2026-04-04T15:30:00Z",d.get("startsAt").utc(d.zone));
    d.offset("startsAt",ZoneOffset.ofHours(10));assertEquals("2026-04-04T16:30:00Z",d.get("startsAt").utc(d.zone));
  }
  @Test public void loadedOverlapAlreadyIdentifiesExactOccurrence(){
    for(String utc:new String[]{"2026-04-04T15:30:07.123456789Z","2026-04-04T16:30:07.123456789Z"}){
      CollectionAvailabilityDates d=dates(utc,null);assertTrue(d.errors().isEmpty());assertEquals(utc,d.get("startsAt").utc(d.zone));assertFalse(d.dirty());
    }
  }
  @Test public void malformedSavedInstantDoesNotCrashAndCanBeUnset(){
    CollectionAvailabilityDates d=dates("invalid",null);assertFalse(d.errors().isEmpty());
    d.enabled("startsAt",false);JsonObject out=new JsonObject();d.apply(out);assertEquals("",value(out,"startsAt"));
  }
  @Test public void invalidOffsetCannotResolveOverlap(){
    CollectionAvailabilityDates d=dates("2026-04-03T15:30:00Z",null);d.date("startsAt",LocalDate.of(2026,4,5));
    d.offset("startsAt",ZoneOffset.UTC);assertFalse(d.errors().isEmpty());
  }
  @Test public void rangeValidationUsesInstantsDuringRepeatedHour(){
    CollectionAvailabilityDates d=dates("2026-04-04T15:45:00Z","2026-04-04T16:15:00Z");
    assertTrue(d.get("endsAt").local.isBefore(d.get("startsAt").local));
    assertTrue(d.errors().isEmpty()); // 02:15 second occurrence is later than 02:45 first.
  }
}
