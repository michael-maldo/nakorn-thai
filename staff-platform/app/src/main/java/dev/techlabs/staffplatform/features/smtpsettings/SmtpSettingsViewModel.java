package dev.techlabs.staffplatform.features.smtpsettings;

import android.app.Application;
import android.os.*;
import androidx.lifecycle.*;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.util.*;
import java.util.concurrent.*;

public final class SmtpSettingsViewModel extends ViewModel {
  private final SmtpSettingsRepository repository;private final Executor ui;
  private final MutableLiveData<SmtpSettingsState> state=new MutableLiveData<>();
  private final AutoCloseable subscription;
  private final Set<Integer> expanded=new HashSet<>(Arrays.asList(0,1,2));
  private SmtpSettingsApi.Snapshot baseline;
  private Map<String,String> draft=new LinkedHashMap<>();
  private String key,recipient="",message="",activity="";
  private boolean replacing,clearing,passwordPresent,passwordValid=true,closed;
  private int passwordRevision;private long generation;
  public static ViewModelProvider.Factory factory(Application app){
    return new ViewModelProvider.Factory(){
      @Override public <T extends ViewModel>T create(Class<T> type){
        Handler main=new Handler(Looper.getMainLooper());
        return type.cast(new SmtpSettingsViewModel(((StaffPlatformApplication)app).smtpSettings(),main::post));
      }
    };
  }
  public SmtpSettingsViewModel(SmtpSettingsRepository repository,Executor ui){
    this.repository=repository;this.ui=ui;key=repository.sessionKey();
    subscription=repository.observeSession(()->ui.execute(this::sessionChanged));publish();load();
  }
  public LiveData<SmtpSettingsState> state(){return state;}
  public SmtpSettingsState current(){return state.getValue();}
  private boolean allowed(){return key!=null&&key.equals(repository.sessionKey());}
  private boolean editable(){return !closed&&allowed()&&activity.isEmpty()&&baseline!=null;}
  private boolean dirty(){return baseline!=null&&(!draft.equals(baseline.fields)||passwordPresent||clearing);}
  public static Map<String,String> validate(Map<String,String> fields){
    Map<String,String> errors=new LinkedHashMap<>();
    for(Map.Entry<String,String> entry:fields.entrySet())
      if(entry.getValue()==null||entry.getValue().length()>500||entry.getValue().chars().anyMatch(c->c<32))
        errors.put(entry.getKey(),"Use at most 500 characters without control characters.");
    String host=Objects.toString(fields.get("host"),"").trim();
    if(!host.isEmpty()&&!host.matches("[A-Za-z0-9.-]{1,253}"))errors.put("host","Use a hostname or IPv4 address, without a URL scheme or spaces (maximum 253 characters).");
    if(fields.containsKey("port"))try{
      // Match backend integer parsing; no silent trimming or decimal conversion.
      int port=Integer.parseInt(fields.get("port"));
      if(port<1||port>65535)throw new NumberFormatException();
    }catch(RuntimeException invalid){errors.put("port","Enter an integer port from 1 to 65535.");}
    String from=Objects.toString(fields.get("from"),"").trim();
    if(!from.isEmpty()&&!from.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
      errors.put("from","Enter a sender email address.");
    if(fields.containsKey("starttls")&&!Arrays.asList("true","false").contains(fields.get("starttls")))
      errors.put("starttls","Choose whether STARTTLS is required.");
    return errors;
  }
  public static String validateRecipient(String value){
    if(value==null||value.trim().isEmpty())return "Enter a test email recipient.";
    String email=value.trim();
    // Deliberately allows dotless domains, like the browser email input; @Email remains authoritative.
    int at=email.indexOf('@');
    if(email.length()>254||at<1||at>64||at!=email.lastIndexOf('@')||at==email.length()-1
        ||email.chars().anyMatch(c->Character.isWhitespace(c)||c<32)
        ||!email.substring(at+1).matches("[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?"))
      return "Enter a valid recipient email address (maximum 254 characters).";
    if(email.substring(at+1).contains("..")||email.startsWith(".")||email.substring(0,at).endsWith(".")||email.substring(0,at).contains(".."))
      return "Enter a valid recipient email address.";
    return "";
  }
  private void publish(){
    Map<String,String> errors=validate(draft);
    if(passwordPresent&&!passwordValid)errors.put("password","Use a replacement of at most 4096 characters; do not paste a masked placeholder.");
    if(passwordPresent&&clearing)errors.put("password","Choose replacement or clearing, not both.");
    if(passwordPresent&&baseline!=null&&!baseline.encryptionAvailable)errors.put("password","The backend credential master key is required for replacements.");
    state.setValue(new SmtpSettingsState(baseline,draft,errors,recipient,validateRecipient(recipient),message,activity,
        expanded,allowed(),dirty(),replacing,clearing,passwordPresent,passwordRevision));
  }
  public void change(String field,String value){
    if(editable()&&SmtpSettingsApi.KEYS.contains(field)){draft.put(field,value);message="";publish();}
  }
  public void recipient(String value){
    if(!closed&&allowed()&&activity.isEmpty()){recipient=value==null?"":value;publish();}
  }
  public void replacePassword(){if(editable()&&baseline.encryptionAvailable){replacing=true;clearing=false;publish();}}
  public void passwordEdited(boolean present,boolean valid){if(editable()){passwordPresent=present;passwordValid=valid;publish();}}
  private void erasePassword(){passwordPresent=false;passwordValid=true;passwordRevision++;}
  public void clearTransientPassword(){
    if(!passwordPresent)return;
    erasePassword();message="Password input cleared for security. Re-enter it before saving a replacement.";publish();
  }
  public void clearExisting(boolean clear){
    if(!editable())return;clearing=clear;if(clear){erasePassword();replacing=false;}publish();
  }
  public void toggleSection(int section){if(section<0||section>2)return;if(!expanded.remove(section))expanded.add(section);publish();}
  public void cancel(){
    if(!editable())return;draft=new LinkedHashMap<>(baseline.fields);erasePassword();replacing=clearing=false;
    message="Changes discarded.";publish();
  }
  public void load(){
    if(closed||!activity.isEmpty()||!allowed())return;
    erasePassword();activity="load";message="";publish();long ticket=++generation;
    repository.load(key).whenComplete((data,error)->ui.execute(()->complete(ticket,data,error,"load",null)));
  }
  public void save(char[] password){
    try{
      if(closed||!allowed()||!current().canSave)return;
      boolean present=SmtpSettingsApi.present(password);
      if(present!=passwordPresent||present&&(password.length>4096||SmtpSettingsApi.masked(password))){
        erasePassword();message="Re-enter the password before saving.";publish();return;
      }
      activity="save";message="";long ticket=++generation;
      CompletableFuture<SmtpSettingsApi.Snapshot> request=repository.save(key,baseline.version,new LinkedHashMap<>(draft),password,clearing);
      erasePassword();publish();
      request.whenComplete((data,error)->ui.execute(()->complete(ticket,data,error,"save",null)));
    }finally{Arrays.fill(password,'\0');}
  }
  public void testConnection(){diagnose(null);}
  public void sendTestEmail(String confirmedRecipient){
    if(!current().canSendEmail||!recipient.trim().equals(confirmedRecipient))return;diagnose(confirmedRecipient);
  }
  private void diagnose(String recipient){
    if(closed||!allowed()||!current().canTest)return;
    activity=recipient==null?"test":"email";message="";publish();long ticket=++generation;String operation=activity;
    repository.diagnose(key,baseline.version,recipient).whenComplete((result,error)->ui.execute(()->complete(ticket,
        result==null?null:result.configuration,error,operation,result==null?null:result.status)));
  }
  private void complete(long ticket,SmtpSettingsApi.Snapshot data,Throwable error,String operation,String status){
    if(closed||ticket!=generation)return;if(!allowed()){sessionChanged();return;}
    activity="";
    if(error==null&&data!=null){
      baseline=data;draft=new LinkedHashMap<>(data.fields);replacing=clearing=false;erasePassword();
      message=operation.equals("save")?"SMTP configuration saved. Configured, enabled and tested are separate states."
          :operation.equals("load")?"":!"VALID".equals(status)?"SMTP diagnostic failed. Check saved configuration and server access."
          :operation.equals("email")?"Test email accepted by the SMTP server. Inbox delivery is not confirmed."
          :"SMTP connection validation succeeded. No email was sent.";
    }else{
      Throwable cause=error;while(cause instanceof CompletionException&&cause.getCause()!=null)cause=cause.getCause();
      int code=cause instanceof ApiFailure?((ApiFailure)cause).status:0;
      message=code==409?"Configuration changed on the backend. Reload and review before retrying."
          :code==400?"Backend validation rejected the request. Check SMTP fields, recipient and enabled email dependencies."
          :"SMTP request failed. Check connection and retry.";
      if(operation.equals("save")){
        erasePassword();message+=" Non-secret edits are retained; replacement input was cleared. The save may have completed if its response was lost. Reload before a deliberate retry.";
      }else if(operation.equals("email"))message+=" Delivery outcome is unknown if the response was lost. Check the recipient before deliberately sending again.";
    }
    publish();
  }
  private void sessionChanged(){
    if(closed||allowed())return;generation++;key=null;baseline=null;draft.clear();recipient="";activity="";
    replacing=clearing=false;erasePassword();message="Session changed. Sign in again.";publish();
  }
  @Override protected void onCleared(){closed=true;generation++;erasePassword();try{subscription.close();}catch(Exception ignored){}}
}
