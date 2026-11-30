package dev.techlabs.staffplatform.auth;
import dev.techlabs.staffplatform.features.smtpsettings.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
/** Test APK only: no SMTP, HTTP or email implementation exists in this fake. */
public final class FakeSmtpSettingsRepository implements SmtpSettingsRepository{
  private final SessionManager sessions;
  public int reads,writes,diagnostics,passwordLength;
  public boolean failLoad,failSave,clearRequested;
  public String lastRecipient;
  public long lastVersion;private long version=7;
  private boolean passwordConfigured=true;
  public Map<String,String> fields=new LinkedHashMap<>();
  public CompletableFuture<SmtpSettingsApi.Diagnostic> pendingDiagnostic;
  public FakeSmtpSettingsRepository(SessionManager sessions){
    this.sessions=sessions;fields.put("host","smtp.example.test");fields.put("port","587");fields.put("username","fixture-user");
    fields.put("from","sender@example.test");fields.put("starttls","true");
  }
  public String sessionKey(){return sessions.adminSessionKey();}
  public AutoCloseable observeSession(Runnable listener){return sessions.observe(listener);}
  public SmtpSettingsApi.Snapshot snapshot(){
    Map<String,String> sources=new LinkedHashMap<>();for(String field:SmtpSettingsApi.KEYS)sources.put(field,"ENVIRONMENT_DEFAULT");sources.put("password","DASHBOARD");
    return new SmtpSettingsApi.Snapshot(version,fields,sources,true,false,passwordConfigured,true,"CONFIGURED","NOT_TESTED","","","");
  }
  private <T>CompletableFuture<T> failed(){
    CompletableFuture<T> result=new CompletableFuture<>();result.completeExceptionally(new IOException("Fixture unavailable"));return result;
  }
  public CompletableFuture<SmtpSettingsApi.Snapshot> load(String key){
    reads++;return key==null||!key.equals(sessionKey())||failLoad?failed():CompletableFuture.completedFuture(snapshot());
  }
  public CompletableFuture<SmtpSettingsApi.Snapshot> save(String key,long version,Map<String,String> fields,char[] password,boolean clear){
    writes++;lastVersion=version;passwordLength=password.length;clearRequested=clear;
    if(key==null||!key.equals(sessionKey())||failSave)return failed();
    this.fields=new LinkedHashMap<>(fields);this.fields.replaceAll((k,v)->v.trim());
    if(clear)passwordConfigured=false;else if(password.length>0)passwordConfigured=true;
    this.version++;return CompletableFuture.completedFuture(snapshot());
  }
  public CompletableFuture<SmtpSettingsApi.Diagnostic> diagnose(String key,long version,String recipient){
    diagnostics++;lastVersion=version;lastRecipient=recipient;
    if(key==null||!key.equals(sessionKey()))return failed();
    return pendingDiagnostic!=null?pendingDiagnostic:CompletableFuture.completedFuture(new SmtpSettingsApi.Diagnostic(snapshot(),"VALID"));
  }
}
