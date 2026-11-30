package dev.techlabs.staffplatform.features.paypal;

import java.util.*;

/** Intentionally contains no secret value, placeholder or request body. */
public final class PayPalSettingsState {
  public final PayPalSettingsApi.Snapshot configuration;
  public final String environment, clientId, message, validation;
  public final boolean authorized, busy, saving, dirty, replacing, clearing, secretPresent, canSave, canTest;
  public final int secretRevision;
  public final Set<Integer> expanded;
  PayPalSettingsState(PayPalSettingsApi.Snapshot configuration, String environment, String clientId,
      String message, String validation, boolean authorized, boolean busy, boolean saving, boolean dirty,
      boolean replacing, boolean clearing, boolean secretPresent, int revision, Set<Integer> expanded) {
    this.configuration=configuration; this.environment=environment; this.clientId=clientId;
    this.message=message; this.validation=validation; this.authorized=authorized; this.busy=busy;
    this.saving=saving; this.dirty=dirty; this.replacing=replacing; this.clearing=clearing;
    this.secretPresent=secretPresent; secretRevision=revision;
    this.expanded=Collections.unmodifiableSet(new HashSet<>(expanded));
    canSave=authorized && !busy && configuration!=null && dirty && validation.isEmpty();
    canTest=authorized && !busy && configuration!=null && configuration.configured && !dirty;
  }
  @Override public String toString() { return "PayPalSettingsState[redacted]"; }
}
