package dev.techlabs.staffplatform.features.reservations;

import java.time.LocalDateTime;
import java.util.*;

public final class Reservation {
  public String id, customerName, phone, email, requestedAt, notes, status, staffNote, updatedBy;
  public boolean phoneVerified;
  public int partySize;
  public long version;
  public void validate() {
    if(id==null || !UUID.fromString(id).toString().equals(id) || customerName==null
        || requestedAt==null || status==null || partySize<1 || version<0)
      throw new IllegalArgumentException("Invalid reservation response");
    LocalDateTime.parse(requestedAt);
  }
  public List<String> actions() {
    if("REQUESTED".equals(status))return Arrays.asList("CONFIRMED","DECLINED","CANCELLED");
    if("CONFIRMED".equals(status))return Arrays.asList("SEATED","NO_SHOW","CANCELLED");
    return Collections.emptyList();
  }
}
