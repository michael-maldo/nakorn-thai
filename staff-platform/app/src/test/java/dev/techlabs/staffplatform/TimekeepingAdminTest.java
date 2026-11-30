package dev.techlabs.staffplatform;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.timekeeping.TimekeepingRepository;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class TimekeepingAdminTest {
  private static TimekeepingRepository.Snapshot decode(String json)throws Exception{
    return TimekeepingRepository.decode(JsonParser.parseString(json).getAsJsonObject(),
        Collections.emptyList(),"Australia/Melbourne",LocalDate.of(2030,10,10));
  }
  @Test public void daylightSavingDayBoundsUseRestaurantTimezone(){
    Instant[] spring=TimekeepingRepository.dayBounds(LocalDate.of(2026,10,4),"Australia/Melbourne");
    Instant[] autumn=TimekeepingRepository.dayBounds(LocalDate.of(2026,4,5),"Australia/Melbourne");
    assertEquals(23,Duration.between(spring[0],spring[1]).toHours());
    assertEquals(25,Duration.between(autumn[0],autumn[1]).toHours());
  }
  @Test public void emptyAndCompleteTotalsComeFromServer()throws Exception{
    TimekeepingRepository.Snapshot s=decode("{\"entries\":[],\"page\":0,\"size\":25,\"totalElements\":4,\"completedSeconds\":7200,\"openShiftCount\":1}");
    assertEquals(4,s.count);assertEquals(1,s.open);assertEquals(0,new BigDecimal("7200").compareTo(s.seconds));
  }
  @Test public void completedAndOpenShiftsRemainDistinct()throws Exception{
    TimekeepingRepository.Snapshot s=decode("{\"entries\":["
        +"{\"id\":\"00000000-0000-0000-0000-000000000001\",\"staffUserId\":\"00000000-0000-0000-0000-000000000002\",\"clockIn\":\"2030-10-10T12:00:00Z\",\"clockOut\":null,\"open\":true},"
        +"{\"id\":\"00000000-0000-0000-0000-000000000003\",\"staffUserId\":\"00000000-0000-0000-0000-000000000002\",\"clockIn\":\"2030-10-09T14:00:00Z\",\"clockOut\":\"2030-10-10T00:00:00Z\",\"open\":false,\"workedSeconds\":36000}],"
        +"\"page\":0,\"size\":25,\"totalElements\":2,\"completedSeconds\":36000,\"openShiftCount\":1}");
    assertTrue(s.shifts.get(0).open);assertNull(s.shifts.get(0).workedSeconds);
    assertEquals(0,new BigDecimal("36000").compareTo(s.shifts.get(1).workedSeconds));
  }
  @Test public void malformedResponsesDoNotBecomeEmptyResults(){
    assertThrows(java.io.IOException.class,()->decode("{\"entries\":[],\"page\":0,\"size\":25,\"totalElements\":0,\"openShiftCount\":0}"));
    assertThrows(java.io.IOException.class,()->decode("{\"entries\":[],\"page\":0,\"size\":25,\"totalElements\":0,\"completedSeconds\":0,\"openShiftCount\":1}"));
  }
}
