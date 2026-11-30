package dev.techlabs.staffplatform.features.restaurantscheduling;

import java.util.*;
public final class RestaurantSchedulingState {
  public final RestaurantSchedulingApi.Snapshot schedule;
  public final boolean authorized, busy, reloadRequired, dirty;
  public final String timezone, message;
  public final Map<String,String> draft;
  public final Set<Integer> expanded;
  public final String editor;
  RestaurantSchedulingState(RestaurantSchedulingApi.Snapshot schedule, boolean authorized, boolean busy,
      boolean reloadRequired, String timezone, String message, Map<String,String> draft, String editor, Set<Integer> expanded) {
    this.schedule = schedule; this.authorized = authorized; this.busy = busy;
    this.reloadRequired = reloadRequired; this.timezone = timezone; this.message = message; this.editor = editor;
    this.draft = Collections.unmodifiableMap(new LinkedHashMap<>(draft));
    this.expanded = Collections.unmodifiableSet(new HashSet<>(expanded));
    dirty = editor != null || schedule != null && !timezone.equals(schedule.timezone);
  }
}
