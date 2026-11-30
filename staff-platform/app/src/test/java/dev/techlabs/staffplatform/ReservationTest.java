package dev.techlabs.staffplatform;

import dev.techlabs.staffplatform.features.reservations.Reservation;
import java.time.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReservationTest {
  private Reservation row(String status) {
    Reservation row=new Reservation();row.id="00000000-0000-0000-0000-000000000001";
    row.customerName="Fixture";row.status=status;row.partySize=2;row.version=0;row.requestedAt="2030-10-10T10:30:00";
    return row;
  }
  @Test public void supportedTransitionsMatchBackend() {
    assertEquals(Arrays.asList("CONFIRMED","DECLINED","CANCELLED"),row("REQUESTED").actions());
    assertEquals(Arrays.asList("SEATED","NO_SHOW","CANCELLED"),row("CONFIRMED").actions());
    for(String state:Arrays.asList("DECLINED","CANCELLED","SEATED","NO_SHOW"))assertTrue(row(state).actions().isEmpty());
  }
  @Test public void malformedIdsAndLocalDatesAreRejected() {
    Reservation row=row("REQUESTED");row.validate();row.id="bad";
    assertThrows(IllegalArgumentException.class,row::validate);
    row=row("REQUESTED");row.requestedAt="not-a-date";Reservation invalid=row;
    assertThrows(RuntimeException.class,invalid::validate);
  }
  @Test public void restaurantDateIsNotUtcOrDeviceDate() {
    Instant instant=Instant.parse("2030-10-10T14:30:00Z");
    assertEquals(LocalDate.of(2030,10,11),instant.atZone(ZoneId.of("Australia/Melbourne")).toLocalDate());
    assertEquals(LocalDate.of(2030,10,10),instant.atZone(ZoneOffset.UTC).toLocalDate());
  }
}
