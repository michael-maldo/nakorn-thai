package dev.techlabs.staffplatform.features.staffadmin;

import com.google.gson.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/** Instrumentation-only fixtures; this implementation never contacts an identity service. */
public final class FakeStaffAdminRepository implements StaffAdminRepository {
  public static final String ADMIN="00000000-0000-0000-0000-000000000001",FOH="00000000-0000-0000-0000-000000000002";
  private final SessionManager sessions;public int reads,writes;public boolean failLoad,failSave,receivedPassword;
  public String savedRole;public boolean savedEnabled;public List<StaffAdminApi.Account> accounts;
  public FakeStaffAdminRepository(SessionManager sessions){
    this.sessions=sessions;
    try{accounts=StaffAdminApi.decode(JsonParser.parseString("[{\"id\":\""+ADMIN+"\",\"username\":\"fixture-admin\",\"role\":\"ADMIN\",\"enabled\":true,\"version\":1},{\"id\":\""+FOH+"\",\"username\":\"fixture-foh\",\"role\":\"FOH\",\"enabled\":true,\"version\":2}]").getAsJsonArray());}
    catch(IOException e){throw new AssertionError(e);}
  }
  public String sessionKey(){return sessions.adminSessionKey();}
  public String username(){return sessions.state().username;}
  public AutoCloseable observeSession(Runnable listener){return sessions.observe(listener);}
  public CompletableFuture<List<StaffAdminApi.Account>> load(String key){
    reads++;if(key==null||!key.equals(sessionKey())||failLoad)return CompletableFuture.failedFuture(new IOException("Fixture unavailable"));
    return CompletableFuture.completedFuture(accounts);
  }
  public CompletableFuture<Void> save(String key,StaffAdminApi.Account original,String name,String role,boolean enabled,char[] secret){
    writes++;receivedPassword=secret.length>0;savedRole=role;savedEnabled=enabled;Arrays.fill(secret,'\0');
    if(key==null||!key.equals(sessionKey())||failSave)return CompletableFuture.failedFuture(new IOException("Fixture failure"));
    List<StaffAdminApi.Account> updated=new ArrayList<>(accounts);
    if(original==null)updated.add(new StaffAdminApi.Account("00000000-0000-0000-0000-000000000003",name,role,true,0));
    else for(int i=0;i<updated.size();i++)if(updated.get(i).id.equals(original.id))
      updated.set(i,new StaffAdminApi.Account(original.id,original.username,role,enabled,original.version+1));
    accounts=updated;return CompletableFuture.completedFuture(null);
  }
}
