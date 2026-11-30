package dev.techlabs.staffplatform.features.businesssettings;

import java.util.*;

public final class BusinessSettingsState {
  public final boolean loading, saving, dirty, authorized, canSave;
  public final Map<String, String> fields, errors;
  public final Set<Integer> expanded;
  public final String message;
  BusinessSettingsState(boolean loading, boolean saving, boolean authorized, boolean dirty,
      Map<String, String> fields, Map<String, String> errors, Set<Integer> expanded, String message) {
    this.loading = loading; this.saving = saving; this.authorized = authorized; this.dirty = dirty;
    this.fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    this.errors = Collections.unmodifiableMap(new LinkedHashMap<>(errors));
    this.expanded = Collections.unmodifiableSet(new HashSet<>(expanded));
    this.message = message;
    canSave = authorized && !loading && !saving && dirty && errors.isEmpty() && !fields.isEmpty();
  }
}
