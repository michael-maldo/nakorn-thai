package dev.techlabs.staffplatform.features.restaurantscheduling;
import com.google.gson.*;
import java.time.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class RestaurantSchedulingApiTest {
  private RestaurantSchedulingApi.Window window(int day,String open,String close) {
    return new RestaurantSchedulingApi.Window(null,day,LocalTime.parse(open),LocalTime.parse(close),true,0,0);
  }
  @Test public void snapshotRetainsTimezoneVersionsIdsAndNullReason() {
    RestaurantSchedulingApi.Snapshot s=SchedulingFixtures.snapshot();
    assertEquals("Australia/Melbourne",s.timezone);assertEquals(3,s.version);
    assertEquals(SchedulingFixtures.WINDOW,s.hours.get(0).id);assertEquals(4,s.hours.get(0).version);
    assertEquals("",s.closedDates.get(0).reason);assertEquals(LocalDate.of(2026,10,4),s.closedDates.get(0).closedDate);
  }
  @Test public void allSevenDaysPreserveIsoMondayToSundayMapping() {
    for(int day=1;day<=7;day++)assertEquals(day,RestaurantSchedulingApi.windowBody(window(day,"09:00","23:00")).get("dayOfWeek").getAsInt());
  }
  @Test public void midnightAndEarlierCloseAreNextDayWithoutChangingSeconds() {
    RestaurantSchedulingApi.Window w=window(1,"09:00:07","00:00:03");
    assertTrue(w.overnight());JsonObject body=RestaurantSchedulingApi.windowBody(w);
    assertEquals("09:00:07",body.get("opensAt").getAsString());assertEquals("00:00:03",body.get("closesAt").getAsString());
    assertTrue(window(7,"17:00","01:00").overnight());assertFalse(window(3,"09:00","23:00").overnight());
  }
  @Test public void equalEndpointsAndFractionalSecondsRejected() {
    assertThrows(IllegalArgumentException.class,()->RestaurantSchedulingApi.windowBody(window(1,"09:00","09:00")));
    assertThrows(IllegalArgumentException.class,()->RestaurantSchedulingApi.windowBody(window(1,"09:00:00.001","23:00")));
  }
  @Test public void invalidDayAndNegativeOrderRejected() {
    assertThrows(IllegalArgumentException.class,()->RestaurantSchedulingApi.windowBody(window(0,"09:00","23:00")));
    assertThrows(IllegalArgumentException.class,()->RestaurantSchedulingApi.windowBody(new RestaurantSchedulingApi.Window(null,1,LocalTime.NOON,LocalTime.MIDNIGHT,true,-1,0)));
  }
  @Test public void multipleAndOverlappingWindowsAreNotInventedValidationErrors()throws Exception {
    JsonObject response=SchedulingFixtures.response();JsonObject row=response.getAsJsonArray("hours").get(0).getAsJsonObject().deepCopy();
    row.addProperty("id","00000000-0000-0000-0000-000000000003");row.addProperty("opensAt","10:00:00");
    response.getAsJsonArray("hours").add(row);assertEquals(2,RestaurantSchedulingApi.decode(response).hours.size());
  }
  @Test public void createOmitsVersionAndEditIncludesVersion() {
    assertFalse(RestaurantSchedulingApi.windowBody(window(1,"09:00","23:00")).has("version"));
    assertEquals(4,RestaurantSchedulingApi.windowBody(SchedulingFixtures.snapshot().hours.get(0)).get("version").getAsLong());
    assertEquals(5,RestaurantSchedulingApi.closureBody(SchedulingFixtures.snapshot().closedDates.get(0)).get("version").getAsLong());
  }
  @Test public void closedDatesRemainLocalRegardlessOfDeviceTimezone() {
    TimeZone original=TimeZone.getDefault();
    try {TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
      assertEquals("2026-10-04",RestaurantSchedulingApi.closureBody(SchedulingFixtures.snapshot().closedDates.get(0)).get("closedDate").getAsString());
    } finally {TimeZone.setDefault(original);}
  }
  @Test public void dstGapAndOverlapWeeklyTimesRemainWallClockValues() {
    for(String value:Arrays.asList("01:30:00","02:30:00","03:30:00"))
      assertEquals(value,RestaurantSchedulingApi.windowBody(window(7,value,"04:00")).get("opensAt").getAsString());
    // Availability, ambiguous booking rejection and closed-date precedence remain backend rules.
  }
  @Test public void timezoneMustBeNamedIanaZoneNotDeviceDefaultOrOffset() {
    assertEquals("Pacific/Auckland",RestaurantSchedulingApi.timezoneBody("Pacific/Auckland",3).get("timezone").getAsString());
    assertThrows(IllegalArgumentException.class,()->RestaurantSchedulingApi.timezoneBody("+10:00",3));
    assertThrows(IllegalArgumentException.class,()->RestaurantSchedulingApi.timezoneBody("Invalid/Zone",3));
  }
  @Test public void reasonLimitAndDateValidation() {
    assertThrows(IllegalArgumentException.class,()->RestaurantSchedulingApi.closureBody(new RestaurantSchedulingApi.Closure(null,LocalDate.of(2026,1,1),String.join("",Collections.nCopies(501,"x")),0)));
    assertThrows(DateTimeException.class,()->LocalDate.parse("2026-02-30"));
  }
  @Test public void incompleteResponsesFailClosed() {
    assertThrows(java.io.IOException.class,()->RestaurantSchedulingApi.decode(new JsonObject()));
  }
}
