package dev.techlabs.staffplatform.features.staffadmin;

import android.app.Application;
import android.os.*;
import androidx.lifecycle.*;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.util.*;
import java.util.concurrent.*;

/** Retains only non-secret form state; password characters are never placed in state or LiveData. */
public final class StaffAdminViewModel extends ViewModel {
  private final StaffAdminRepository repo;private final Executor ui;private final AutoCloseable subscription;
  private final MutableLiveData<StaffAdminState> state=new MutableLiveData<>();
  private String key,username="",role="FOH",message="";
  private boolean loading,saving,needsReload,editing,enabled=true,passwordEntered,closed;
  private List<StaffAdminApi.Account> accounts;private StaffAdminApi.Account original;private long generation;
  public static ViewModelProvider.Factory factory(Application app){return new ViewModelProvider.Factory(){
    @Override public <T extends ViewModel>T create(Class<T> type){Handler h=new Handler(Looper.getMainLooper());
      return type.cast(new StaffAdminViewModel(((StaffPlatformApplication)app).staffAdmin(),h::post));}
  };}
  public StaffAdminViewModel(StaffAdminRepository repo,Executor ui){
    this.repo=repo;this.ui=ui;key=repo.sessionKey();subscription=repo.observeSession(()->ui.execute(this::sessionChanged));publish();load();
  }
  public LiveData<StaffAdminState> state(){return state;}public StaffAdminState current(){return state.getValue();}
  private boolean allowed(){return key!=null&&key.equals(repo.sessionKey());}
  private void publish(){state.setValue(new StaffAdminState(allowed(),loading,saving,needsReload,accounts,original,editing,username,role,enabled,passwordEntered,message));}
  private void sessionChanged(){
    if(closed||allowed())return;generation++;key=null;accounts=null;original=null;editing=false;username="";role="FOH";passwordEntered=false;
    loading=saving=false;message="Session changed. Sign in again.";publish();
  }
  private boolean valid(long ticket){if(closed||ticket!=generation)return false;if(!allowed()){sessionChanged();return false;}return true;}
  public void load(){
    if(closed||!allowed()||loading||saving||current().dirty)return;
    loading=true;message="";long ticket=++generation;publish();
    repo.load(key).whenComplete((list,error)->ui.execute(()->{
      if(!valid(ticket))return;loading=false;if(error!=null||list==null){failure(error,false);return;}
      accounts=list;needsReload=false;editing=false;original=null;username="";passwordEntered=false;message="";publish();
    }));
  }
  public void add(){if(!current().editable())return;editing=true;original=null;username="";role="FOH";enabled=true;passwordEntered=false;message="";publish();}
  public void edit(StaffAdminApi.Account account){if(!current().editable()||!accounts.contains(account))return;
    editing=true;original=account;username=account.username;role=account.role;enabled=account.enabled;passwordEntered=false;message="";publish();}
  public void name(String value){if(current().editable()&&editing&&original==null){username=value;publish();}}
  public void role(String value){if(current().editable()&&editing&&StaffAdminApi.ROLES.contains(value)){role=value;publish();}}
  public void enabled(boolean value){if(current().editable()&&editing&&original!=null){enabled=value;publish();}}
  public void passwordEntered(boolean value){if(editing&&passwordEntered!=value){passwordEntered=value;publish();}}
  public void passwordCleared(){if(passwordEntered){passwordEntered=false;message="Password cleared; re-enter it if needed.";publish();}}
  public void cancel(){if(loading||saving)return;editing=false;original=null;username="";role="FOH";passwordEntered=false;
    message=needsReload?"Reload accounts before making changes.":"";publish();}
  public boolean save(char[] password){
    if(!current().editable()||!editing){Arrays.fill(password,'\0');return false;}
    String validation=StaffAdminApi.validate(username,role,original==null,password);
    if(validation==null&&original!=null&&original.enabled&&original.role.equals("ADMIN")
        &&(!enabled||!role.equals("ADMIN"))&&accounts.stream().filter(a->a.enabled&&a.role.equals("ADMIN")).count()<2)
      validation="Keep at least one enabled administrator.";
    if(validation!=null){Arrays.fill(password,'\0');message=validation;publish();return false;}
    final boolean hadPassword=password.length>0;
    saving=true;passwordEntered=false;message="";long ticket=++generation;publish();
    repo.save(key,original,username,role,enabled,password).whenComplete((ignored,error)->ui.execute(()->{
      Arrays.fill(password,'\0');if(!valid(ticket))return;saving=false;
      if(error!=null){failure(error,true);if(hadPassword&&allowed()){message+=" Password cleared; re-enter it after resolving the error.";publish();}return;}
      editing=false;original=null;message="Staff account saved. Updated accounts must sign in again.";
      needsReload=true;loading=true;publish();
      repo.load(key).whenComplete((list,loadError)->ui.execute(()->{
        if(!valid(ticket))return;loading=false;if(loadError!=null||list==null){
          message="Account saved, but reload failed. Reload before editing again.";publish();return;
        }
        accounts=list;needsReload=false;publish();
      }));
    }));
    return true;
  }
  private void failure(Throwable error,boolean write){
    while(error instanceof CompletionException&&error.getCause()!=null)error=error.getCause();
    int status=error instanceof ApiFailure?((ApiFailure)error).status:0;
    if(status==401||status==403){key=null;sessionChanged();return;}
    if(write&&(status==404||status==409||status==0||status>=500))needsReload=true;
    message=status==409?(original==null?"Username already exists or account data conflicts. Reload accounts before retrying.":"Account changed or this update would remove the last enabled administrator. Reload accounts before retrying.")
        :status==404?"This account no longer exists. Reload accounts."
        :write&&(status==0||status>=500)?"Save outcome is uncertain. Reload accounts before retrying."
        :status==400?"Check the account fields and password; the server rejected this request."
        :status>0?"Account request failed (HTTP "+status+"). Reload and try again."
        :error instanceof java.io.IOException&&error.getMessage()!=null&&error.getMessage().startsWith("Invalid staff")
            ?error.getMessage():"Staff accounts unavailable. Check your connection and reload.";
    publish();
  }
  @Override protected void onCleared(){closed=true;generation++;try{subscription.close();}catch(Exception ignored){}}
}
