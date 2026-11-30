package dev.techlabs.staffplatform;
import dev.techlabs.staffplatform.features.timekeeping.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class TimekeepingCommandTest {
  String id="00000000-0000-0000-0000-000000000001",zone="Australia/Melbourne";
  @Test public void overnightManualEntryUsesExplicitRestaurantOffsets(){
    com.google.gson.JsonObject body=TimekeepingCommand.entry(null,id,"2026-10-10T23:00:00+11:00","2026-10-11T01:00:00+11:00","shift",zone);
    assertEquals("2026-10-10T12:00:00Z",body.get("clockIn").getAsString());
    assertEquals("2026-10-10T14:00:00Z",body.get("clockOut").getAsString());
  }
  @Test public void springGapAndIncorrectOffsetAreRejected(){
    assertThrows(IllegalArgumentException.class,()->TimekeepingCommand.timestamp("2026-10-04T02:30:00+10:00",zone));
    assertThrows(IllegalArgumentException.class,()->TimekeepingCommand.timestamp("2026-10-04T04:00:00+10:00",zone));
  }
  @Test public void overlapRequiresCorrectExplicitOffset(){
    assertNotEquals(TimekeepingCommand.timestamp("2026-04-05T02:30:00+11:00",zone),
        TimekeepingCommand.timestamp("2026-04-05T02:30:00+10:00",zone));
  }
  @Test public void invalidReasonAndRangeAreRejected(){
    assertThrows(IllegalArgumentException.class,()->TimekeepingCommand.entry(null,id,"2026-10-10T12:00:00+11:00","2026-10-10T11:00:00+11:00","reason",zone));
    assertThrows(IllegalArgumentException.class,()->TimekeepingCommand.entry(null,id,"2026-10-10T12:00:00+11:00","2026-10-10T13:00:00+11:00"," ",zone));
  }
  @Test public void correctionReopensWithExplicitNullAndVersion(){
    TimekeepingRepository.Shift shift=new TimekeepingRepository.Shift();shift.version=2L;
    com.google.gson.JsonObject body=TimekeepingCommand.entry(shift,id,"2026-10-10T12:00:00+11:00","","repair",zone);
    assertTrue(body.has("clockOut"));assertTrue(body.get("clockOut").isJsonNull());assertEquals(2,body.get("version").getAsLong());
  }
}
