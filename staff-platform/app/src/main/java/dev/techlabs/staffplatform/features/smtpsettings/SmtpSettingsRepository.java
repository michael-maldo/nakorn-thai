package dev.techlabs.staffplatform.features.smtpsettings;

import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public interface SmtpSettingsRepository {
  String sessionKey();
  AutoCloseable observeSession(Runnable listener);
  CompletableFuture<SmtpSettingsApi.Snapshot> load(String key);
  /** Copies the caller's transient buffer immediately; never stores credentials for retry. */
  CompletableFuture<SmtpSettingsApi.Snapshot> save(String key,long version,Map<String,String> fields,char[] password,boolean clear);
  CompletableFuture<SmtpSettingsApi.Diagnostic> diagnose(String key,long version,String recipient);

  final class Backend implements SmtpSettingsRepository {
    private final SessionManager sessions;
    public Backend(SessionManager sessions){this.sessions=sessions;}
    public String sessionKey(){return sessions.adminSessionKey();}
    public AutoCloseable observeSession(Runnable listener){return sessions.observe(listener);}
    public CompletableFuture<SmtpSettingsApi.Snapshot> load(String key){
      return sessions.authorized(key,(api,bearer)->SmtpSettingsApi.decode(api.protectedJson(
          SmtpSettingsApi.PATH,SmtpSettingsApi.CSRF,bearer,null,()->key.equals(sessionKey()))));
    }
    public CompletableFuture<SmtpSettingsApi.Snapshot> save(String key,long version,Map<String,String> fields,char[] password,boolean clear){
      char[] owned=password.clone();Map<String,String> draft=new LinkedHashMap<>(fields);
      CompletableFuture<SmtpSettingsApi.Snapshot> request=sessions.authorized(key,(api,bearer)->{
        JsonObject body=null;
        try{
          body=SmtpSettingsApi.update(version,draft,owned,clear);Arrays.fill(owned,'\0');
          return SmtpSettingsApi.decode(api.protectedJson(SmtpSettingsApi.PATH+"/SMTP",SmtpSettingsApi.CSRF,
              bearer,body,()->key.equals(sessionKey())));
        }finally{Arrays.fill(owned,'\0');if(body!=null)body.remove("secrets");}
      });
      return request.whenComplete((data,error)->Arrays.fill(owned,'\0'));
    }
    public CompletableFuture<SmtpSettingsApi.Diagnostic> diagnose(String key,long version,String recipient){
      return sessions.authorized(key,(api,bearer)->{
        JsonObject body=new JsonObject();body.addProperty("version",version);
        if(recipient!=null)body.addProperty("recipient",recipient);
        return SmtpSettingsApi.diagnostic(api.protectedPost(
            SmtpSettingsApi.PATH+"/SMTP/"+(recipient==null?"test":"test-email"),SmtpSettingsApi.CSRF,
            bearer,body,()->key.equals(sessionKey())));
      });
    }
  }
}
