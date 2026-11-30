package dev.techlabs.staffplatform.features.staffadmin;

import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Uses the existing serialized ADMIN transport and revokes local access after self-update. */
public interface StaffAdminRepository {
  String sessionKey();String username();AutoCloseable observeSession(Runnable listener);
  CompletableFuture<List<StaffAdminApi.Account>> load(String key);
  CompletableFuture<Void> save(String key,StaffAdminApi.Account original,String username,String role,boolean enabled,char[] password);
  final class Backend implements StaffAdminRepository {
    private final SessionManager sessions;
    public Backend(SessionManager sessions){this.sessions=sessions;}
    public String sessionKey(){return sessions.adminSessionKey();}
    public String username(){return sessions.state().username;}
    public AutoCloseable observeSession(Runnable listener){return sessions.observe(listener);}
    public CompletableFuture<List<StaffAdminApi.Account>> load(String key){
      return sessions.authorized(key,(api,bearer)->StaffAdminApi.decode(api.protectedArray(StaffAdminApi.PATH,bearer,()->key.equals(sessions.adminSessionKey()))));
    }
    public CompletableFuture<Void> save(String key,StaffAdminApi.Account original,String username,String role,boolean enabled,char[] password){
      final boolean self=original!=null&&original.username.equals(username());
      CompletableFuture<Void> result=sessions.authorized(key,(api,bearer)->{
        JsonObject body=null;boolean invalidate=false;
        try{
          body=StaffAdminApi.request(original,username,role,enabled,password);
          if(original==null)api.protectedPost(StaffAdminApi.PATH,StaffAdminApi.CSRF,bearer,body,()->key.equals(sessions.adminSessionKey()));
          else api.protectedJson(StaffAdminApi.PATH+"/"+original.id,StaffAdminApi.CSRF,bearer,body,()->key.equals(sessions.adminSessionKey()));
          invalidate=self;return null;
        }catch(java.io.IOException failure){
          // A timeout or server failure may follow an applied self-update.
          if(self&&(!(failure instanceof ApiFailure)||((ApiFailure)failure).status>=500))invalidate=true;
          throw failure;
        }catch(RuntimeException failure){
          // A malformed response after a self-update is also an uncertain outcome.
          if(self)invalidate=true;
          throw failure;
        }finally{
          if(body!=null)body.remove("password");Arrays.fill(password,'\0');
          if(invalidate&&key.equals(sessions.adminSessionKey()))sessions.logout();
        }
      });
      return result.whenComplete((ignored,error)->Arrays.fill(password,'\0'));
    }
  }
}
