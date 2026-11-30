package dev.techlabs.staffplatform.features.paypal;

import android.app.Application;
import android.os.*;
import androidx.lifecycle.*;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.util.*;
import java.util.concurrent.*;

public final class PayPalSettingsViewModel extends ViewModel {
  private final PayPalSettingsRepository repository;
  private final Executor ui;
  private final MutableLiveData<PayPalSettingsState> state=new MutableLiveData<>();
  private final AutoCloseable subscription;
  private final Set<Integer> expanded=new HashSet<>(Arrays.asList(0,1,2,3,4));
  private PayPalSettingsApi.Snapshot baseline;
  private String key, environment="", clientId="", message="";
  private boolean busy, saving, replacing, clearing, secretPresent, secretValid=true, closed;
  private int secretRevision;
  private long generation;
  public static ViewModelProvider.Factory factory(Application application) {
    return new ViewModelProvider.Factory() {
      @Override public <T extends ViewModel> T create(Class<T> type) {
        Handler main=new Handler(Looper.getMainLooper());
        return type.cast(new PayPalSettingsViewModel(((StaffPlatformApplication)application).paypalSettings(),main::post));
      }
    };
  }
  public PayPalSettingsViewModel(PayPalSettingsRepository repository, Executor ui) {
    this.repository=repository; this.ui=ui; key=repository.sessionKey();
    subscription=repository.observeSession(()->ui.execute(this::sessionChanged));
    publish(); load();
  }
  public LiveData<PayPalSettingsState> state() { return state; }
  public PayPalSettingsState current() { return state.getValue(); }
  private boolean allowed() { return key!=null && key.equals(repository.sessionKey()); }
  private boolean editable() { return !closed && allowed() && !busy && baseline!=null; }
  private boolean dirty() {
    return baseline!=null && (!environment.equals(baseline.environment) || !clientId.equals(baseline.clientId)
        || secretPresent || clearing);
  }
  private String validation() {
    if (baseline==null) return "";
    if (!environment.equals("sandbox") && !environment.equals("live")) return "Choose Sandbox or Live.";
    if (clientId.length()>500 || clientId.chars().anyMatch(c->c<32)) return "Client ID must be at most 500 characters without control characters.";
    if (secretPresent && !secretValid) return "Enter a replacement of at most 4096 characters; masked placeholders are not credentials.";
    if (clearing && secretPresent) return "Choose replacement or clearing, not both.";
    if (secretPresent && !baseline.encryptionAvailable) return "The backend credential master key is required before replacing secrets.";
    return "";
  }
  private void publish() {
    state.setValue(new PayPalSettingsState(baseline,environment,clientId,message,validation(),allowed(),busy,saving,
        dirty(),replacing,clearing,secretPresent,secretRevision,expanded));
  }
  public void editEnvironment(String value) { if(editable()){ environment=value; message=""; publish(); } }
  public void editClientId(String value) { if(editable()){ clientId=value; message=""; publish(); } }
  public void replaceSecret() { if(editable() && baseline.encryptionAvailable){ replacing=true; clearing=false; publish(); } }
  /** Presence/validity only: secret characters never enter LiveData or this ViewModel. */
  public void secretEdited(boolean present, boolean valid) {
    if(editable()){ secretPresent=present; secretValid=valid; publish(); }
  }
  public void clearExisting(boolean clear) {
    if(!editable()) return;
    clearing=clear; if(clear){ eraseSecret(); replacing=false; } publish();
  }
  private void eraseSecret(){ secretPresent=false; secretValid=true; secretRevision++; }
  public void clearTransientSecret() {
    if(!secretPresent) return;
    eraseSecret(); message="Secret input cleared for security. Re-enter it before saving a replacement."; publish();
  }
  public void toggleSection(int section) {
    if(section<0 || section>4) return;
    if(!expanded.remove(section)) expanded.add(section); publish();
  }
  public void cancel() {
    if(!editable()) return;
    environment=baseline.environment; clientId=baseline.clientId;
    eraseSecret(); replacing=clearing=false; message="Changes discarded."; publish();
  }
  public void load() {
    if(closed || busy || !allowed()) return;
    eraseSecret(); busy=true; message=""; publish(); final long ticket=++generation;
    repository.load(key).whenComplete((data,error)->ui.execute(()->complete(ticket,data,error,"load",null)));
  }
  /** Always wipes the caller's buffer, even if saving is rejected. Never caches it for retry. */
  public void save(char[] replacement) {
    try {
      if(!current().canSave || !allowed()) return;
      boolean present=false;
      for(char c:replacement) if(!Character.isWhitespace(c)){present=true; break;}
      if(present!=secretPresent || (present && (replacement.length>4096 || masked(replacement)))) {
        eraseSecret(); message="Re-enter the secret before saving."; publish(); return;
      }
      busy=saving=true; message=""; final long ticket=++generation;
      CompletableFuture<PayPalSettingsApi.Snapshot> request=
          repository.save(key,baseline.version,environment,clientId,replacement,clearing);
      eraseSecret(); publish();
      request.whenComplete((data,error)->ui.execute(()->complete(ticket,data,error,"save",null)));
    } finally { Arrays.fill(replacement,'\0'); }
  }
  public static boolean masked(char[] input) {
    if(input.length==0) return false;
    for(char c:input) if(c!='*' && c!='•' && c!='●') return false;
    return true;
  }
  public void test() {
    if(!current().canTest || !allowed()) return;
    busy=true; message=""; publish(); final long ticket=++generation;
    repository.test(key,baseline.version).whenComplete((result,error)->ui.execute(()->complete(ticket,
        result==null?null:result.configuration,error,"test",result==null?null:result.status)));
  }
  private void complete(long ticket, PayPalSettingsApi.Snapshot data, Throwable error, String operation, String status) {
    if(closed || ticket!=generation) return;
    if(!allowed()){ sessionChanged(); return; }
    busy=saving=false;
    if(error==null && data!=null){
      baseline=data; environment=data.environment; clientId=data.clientId; replacing=clearing=false; eraseSecret();
      message=operation.equals("save")?"PayPal configuration saved. Checkout may require testing and explicit re-enablement in Business Settings."
          : operation.equals("test")?("VALID".equals(status)?"Connection validation succeeded. No payment was created.":"Connection validation failed. Check saved configuration and provider access."):"";
    } else {
      // Do not display arbitrary exception/backend bodies: a provider error could contain credential material.
      Throwable cause=error;
      while(cause instanceof CompletionException && cause.getCause()!=null) cause=cause.getCause();
      int code=cause instanceof ApiFailure?((ApiFailure)cause).status:0;
      message=code==409?"Configuration changed. Reload and review before retrying."
          : code==400?"Backend validation rejected the request. Check configuration, pending PayPal orders and available payment methods."
          : "PayPal settings request failed. Check connection and retry.";
      if(operation.equals("save")){
        eraseSecret(); message+=" Non-secret edits are retained; replacement input was cleared. A lost response may mean the save completed. Reload to confirm; re-enter secrets for any deliberate retry.";
      }
    }
    publish();
  }
  private void sessionChanged() {
    if(closed || allowed()) return;
    generation++; key=null; baseline=null; environment=clientId=""; busy=saving=false;
    replacing=clearing=false; eraseSecret(); message="Session changed. Sign in again."; publish();
  }
  @Override protected void onCleared(){
    closed=true; generation++; eraseSecret();
    try{subscription.close();}catch(Exception ignored){}
  }
}
