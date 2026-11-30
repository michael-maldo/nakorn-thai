package dev.techlabs.staffplatform.features.smtpsettings;

import java.util.*;

/** Password characters and HTTP payloads are intentionally absent from observable state. */
public final class SmtpSettingsState {
  public final SmtpSettingsApi.Snapshot configuration;
  public final Map<String,String> fields,errors;
  public final String recipient,recipientError,message,activity;
  public final Set<Integer> expanded;
  public final boolean authorized,busy,dirty,replacing,clearing,passwordPresent,canSave,canTest,canSendEmail;
  public final int passwordRevision;
  SmtpSettingsState(SmtpSettingsApi.Snapshot configuration,Map<String,String> fields,Map<String,String> errors,
      String recipient,String recipientError,String message,String activity,Set<Integer> expanded,
      boolean authorized,boolean dirty,boolean replacing,boolean clearing,boolean passwordPresent,int passwordRevision){
    this.configuration=configuration;this.fields=Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    this.errors=Collections.unmodifiableMap(new LinkedHashMap<>(errors));this.recipient=recipient;this.recipientError=recipientError;
    this.message=message;this.activity=activity;this.expanded=Collections.unmodifiableSet(new HashSet<>(expanded));
    this.authorized=authorized;busy=!activity.isEmpty();this.dirty=dirty;this.replacing=replacing;this.clearing=clearing;
    this.passwordPresent=passwordPresent;this.passwordRevision=passwordRevision;
    canSave=authorized&&!busy&&configuration!=null&&dirty&&errors.isEmpty();
    canTest=authorized&&!busy&&configuration!=null&&configuration.configured&&!dirty;
    canSendEmail=canTest&&!recipient.isEmpty()&&recipientError.isEmpty();
  }
  @Override public String toString(){return "SmtpSettingsState[redacted]";}
}
