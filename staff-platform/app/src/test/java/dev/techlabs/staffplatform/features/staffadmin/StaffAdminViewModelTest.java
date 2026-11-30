package dev.techlabs.staffplatform.features.staffadmin;

import androidx.arch.core.executor.*;
import com.google.gson.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import static org.junit.Assert.*;

public class StaffAdminViewModelTest {
  static final String A="00000000-0000-0000-0000-000000000001",B="00000000-0000-0000-0000-000000000002";
  static List<StaffAdminApi.Account> fixture()throws IOException{
    return StaffAdminApi.decode(JsonParser.parseString("[{\"id\":\""+A+"\",\"username\":\"admin\",\"role\":\"ADMIN\",\"enabled\":true,\"version\":2},{\"id\":\""+B+"\",\"username\":\"foh\",\"role\":\"FOH\",\"enabled\":true,\"version\":5}]").getAsJsonArray());
  }
  static final class Fake implements StaffAdminRepository {
    String key="session",who="admin";Runnable observer=()->{};int reads,writes;List<StaffAdminApi.Account> accounts;Throwable failure;
    CompletableFuture<List<StaffAdminApi.Account>> pendingLoad;CompletableFuture<Void> pendingSave;JsonObject body;
    Fake()throws IOException{accounts=fixture();}
    public String sessionKey(){return key;}public String username(){return who;}
    public AutoCloseable observeSession(Runnable r){observer=r;return ()->{};}
    public CompletableFuture<List<StaffAdminApi.Account>> load(String k){
      if(k==null||!k.equals(key))return CompletableFuture.failedFuture(new IOException("denied"));
      reads++;if(pendingLoad!=null)return pendingLoad;if(failure!=null)return CompletableFuture.failedFuture(failure);
      return CompletableFuture.completedFuture(accounts);
    }
    public CompletableFuture<Void> save(String k,StaffAdminApi.Account original,String user,String role,boolean enabled,char[] password){
      writes++;body=StaffAdminApi.request(original,user,role,enabled,password);Arrays.fill(password,'\0');
      if(pendingSave!=null)return pendingSave;if(failure!=null)return CompletableFuture.failedFuture(failure);return CompletableFuture.completedFuture(null);
    }
    void revoke(){key=null;observer.run();}
  }
  Fake repo;StaffAdminViewModel vm;
  @Before public void setup()throws Exception{ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor(){
    public void executeOnDiskIO(Runnable r){r.run();}public void postToMainThread(Runnable r){r.run();}public boolean isMainThread(){return true;}
  });repo=new Fake();}
  void start(){vm=new StaffAdminViewModel(repo,Runnable::run);}char[] secret(){return "test-password-123".toCharArray();}
  @After public void close(){if(vm!=null)vm.onCleared();ArchTaskExecutor.getInstance().setDelegate(null);}
  @Test public void loadPreservesOrderAndFields(){start();assertEquals(2,vm.current().accounts.size());assertEquals("admin",vm.current().accounts.get(0).username);}
  @Test public void emptyListIsDifferentFromFailure()throws Exception{repo.accounts=Collections.emptyList();start();assertNotNull(vm.current().accounts);assertTrue(vm.current().accounts.isEmpty());}
  @Test public void pendingLoadAndErrorDoNotInventEmptyList(){repo.pendingLoad=new CompletableFuture<>();start();assertTrue(vm.current().loading);repo.pendingLoad.completeExceptionally(new IOException("offline"));assertNull(vm.current().accounts);}
  @Test public void malformedDtosRejected(){
    for(String json:new String[]{"[{}]","[{\"id\":\"bad\",\"username\":\"admin\",\"role\":\"ADMIN\",\"enabled\":true,\"version\":0}]",
        "[{\"id\":\""+A+"\",\"username\":\"admin\",\"role\":\"FOH\",\"enabled\":\"true\",\"version\":0}]"}){
      assertThrows(IOException.class,()->StaffAdminApi.decode(JsonParser.parseString(json).getAsJsonArray()));
    }
  }
  @Test public void anonymousCannotReadOrWrite(){repo.key=null;start();vm.add();vm.save(secret());assertFalse(vm.current().authorized);assertEquals(0,repo.reads);assertEquals(0,repo.writes);}
  @Test public void createUsesActualFieldsAndClearsSecret(){
    start();vm.add();vm.name("new.staff");vm.role("BOH");char[] secret=secret();assertTrue(vm.save(secret));
    assertEquals("new.staff",repo.body.get("username").getAsString());assertEquals("BOH",repo.body.get("role").getAsString());
    assertFalse(repo.body.has("enabled"));assertFalse(repo.body.has("version"));assertArrayEquals(new char[secret.length],secret);assertEquals(1,repo.writes);
  }
  @Test public void invalidUsernameAndMissingPasswordPreventWrite(){start();vm.add();vm.name("Bad");assertFalse(vm.save(secret()));vm.name("valid");assertFalse(vm.save(new char[0]));assertEquals(0,repo.writes);}
  @Test public void passwordLengthAndUtf8ByteLimitsAreEnforced(){
    assertNotNull(StaffAdminApi.validate("valid","FOH",true,"short".toCharArray()));
    assertNotNull(StaffAdminApi.validate("valid","FOH",true,"ééééééééééééééééééééééééééééééééééééé".toCharArray()));
    assertNull(StaffAdminApi.validate("valid","FOH",true,"abcdefghijkl".toCharArray()));
    assertNull(StaffAdminApi.validate("valid","FOH",false,new char[0]));
  }
  @Test public void unsupportedRoleIsRejected(){assertNotNull(StaffAdminApi.validate("valid","OWNER",true,secret()));}
  @Test public void editKeepsUsernameAndVersionOmitsBlankPassword(){
    start();vm.edit(vm.current().accounts.get(1));vm.name("changed");vm.role("BOH");vm.enabled(false);assertTrue(vm.save(new char[0]));
    assertEquals("BOH",repo.body.get("role").getAsString());assertFalse(repo.body.get("enabled").getAsBoolean());assertEquals(5,repo.body.get("version").getAsLong());
    assertFalse(repo.body.has("username"));assertFalse(repo.body.has("password"));
  }
  @Test public void passwordReplacementUsesExistingUpdateField(){
    start();vm.edit(vm.current().accounts.get(1));vm.save(secret());assertTrue(repo.body.has("password"));assertEquals(5,repo.body.get("version").getAsInt());
  }
  @Test public void lastEnabledAdminCannotBeDisabledOrDemoted(){
    start();vm.edit(vm.current().accounts.get(0));vm.enabled(false);assertFalse(vm.save(new char[0]));vm.enabled(true);vm.role("FOH");
    assertFalse(vm.save(new char[0]));assertEquals(0,repo.writes);assertTrue(vm.current().message.contains("administrator"));
  }
  @Test public void anotherEnabledAdminPermitsSelfDemotion()throws Exception{
    repo.accounts=new ArrayList<>(fixture());repo.accounts.add(new StaffAdminApi.Account("00000000-0000-0000-0000-000000000003","other","ADMIN",true,1));
    start();vm.edit(vm.current().accounts.get(0));vm.role("FOH");assertTrue(vm.save(new char[0]));assertEquals(1,repo.writes);
  }
  @Test public void cancelDropsDraftAndNeverWrites(){start();vm.edit(vm.current().accounts.get(1));vm.role("BOH");assertTrue(vm.current().dirty);vm.cancel();assertFalse(vm.current().editing);assertEquals(0,repo.writes);}
  @Test public void refreshDoesNotDiscardDirtyEditor(){start();vm.add();vm.name("draft");vm.load();assertEquals(1,repo.reads);assertEquals("draft",vm.current().username);}
  @Test public void conflictPreservesNonsecretDraftAndRequiresReload(){
    start();vm.add();vm.name("duplicate");repo.failure=new ApiFailure(409,"conflict");vm.save(secret());assertTrue(vm.current().needsReload);assertTrue(vm.current().message.contains("Username already exists"));assertEquals("duplicate",vm.current().username);vm.save(secret());assertEquals(1,repo.writes);
    vm.cancel();repo.failure=null;vm.load();assertFalse(vm.current().needsReload);
  }
  @Test public void invalidFieldsResponsePreservesNonsecretDraft(){start();vm.add();vm.name("valid");repo.failure=new ApiFailure(400,"invalid");vm.save(secret());assertFalse(vm.current().needsReload);assertEquals("valid",vm.current().username);}
  @Test public void uncertainWriteCannotBeReplayed(){start();vm.add();vm.name("valid");repo.failure=new IOException("offline");vm.save(secret());assertTrue(vm.current().needsReload);vm.save(secret());assertEquals(1,repo.writes);}
  @Test public void duplicateSubmissionsBlocked(){start();vm.add();vm.name("valid");repo.pendingSave=new CompletableFuture<>();vm.save(secret());vm.save(secret());assertEquals(1,repo.writes);}
  @Test public void staleLoadAndSessionRevocationClearData(){repo.pendingLoad=new CompletableFuture<>();start();repo.revoke();repo.pendingLoad.complete(fixtureUnchecked());assertNull(vm.current().accounts);assertFalse(vm.current().authorized);}
  List<StaffAdminApi.Account> fixtureUnchecked(){try{return fixture();}catch(IOException e){throw new AssertionError(e);}}
  @Test public void staleSaveDoesNotRestorePrivilegedData(){start();vm.edit(vm.current().accounts.get(1));vm.role("BOH");repo.pendingSave=new CompletableFuture<>();vm.save(new char[0]);repo.revoke();repo.pendingSave.complete(null);assertNull(vm.current().accounts);}
  @Test public void nonsecretDraftRetainedAcrossObserverReattachment(){start();vm.add();vm.name("draft");vm.role("BOH");vm.passwordEntered(true);vm.passwordCleared();
    androidx.lifecycle.Observer<StaffAdminState> observer=s->{};vm.state().observeForever(observer);vm.state().removeObserver(observer);
    assertEquals("draft",vm.current().username);assertEquals("BOH",vm.current().role);assertFalse(vm.current().passwordEntered);
  }
}
