package dev.techlabs.staffplatform.features.timekeeping;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.*;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import java.time.LocalDate;

public final class TimekeepingViewModel extends ViewModel {
  public static final class State {
    public TimekeepingRepository.Snapshot snapshot;
    public boolean loading, busy, verifying;
    public String error="", selectedId, selectedName, auditText, auditId;
    public int auditPage;
    public Boolean selectedOpen;
  }
  private final TimekeepingRepository repo;
  private final Handler ui=new Handler(Looper.getMainLooper());
  private final MutableLiveData<State> state=new MutableLiveData<>();
  private final AutoCloseable subscription;
  private final State data=new State();
  private String key;
  private LocalDate date;
  private int page;
  private long generation;
  private boolean closed, refreshAfterVerify;
  private String reconciliationMessage;
  public static ViewModelProvider.Factory factory(Application app){
    return new ViewModelProvider.Factory(){
      @Override public <T extends ViewModel>T create(Class<T> type){
        return type.cast(new TimekeepingViewModel(new TimekeepingRepository(((StaffPlatformApplication)app).sessions())));
      }
    };
  }
  public TimekeepingViewModel(TimekeepingRepository repo){
    this.repo=repo;key=repo.sessionKey();subscription=repo.observe(()->ui.post(this::sessionChanged));
    state.setValue(data);refresh();
  }
  public LiveData<State> state(){return state;}
  private void sessionChanged(){
    if(closed||key!=null&&key.equals(repo.sessionKey()))return;
    generation++;key=null;data.snapshot=null;data.loading=false;data.busy=false;data.verifying=false;
    data.selectedId=null;data.selectedName=null;data.selectedOpen=null;data.auditText=null;
    data.error="Session expired or changed.";state.setValue(data);
  }
  public void resume(){
    if(closed||key==null||data.loading||data.busy||data.verifying)return;
    if(data.selectedId!=null){refreshAfterVerify=true;verifyEmployee();}else refresh();
  }
  public void selectEmployee(String id,String name){
    if(closed||key==null||data.busy||data.loading||data.verifying||data.snapshot==null)return;
    boolean found=false;
    for(dev.techlabs.staffplatform.features.staffadmin.StaffAdminApi.Account account:data.snapshot.accounts)
      if(account.enabled&&account.id.equals(id)&&account.username.equals(name))found=true;
    if(!found)return;
    data.selectedId=id;data.selectedName=name;data.selectedOpen=null;verifyEmployee();
  }
  public void verifyEmployee(){
    if(closed||key==null||data.selectedId==null||data.verifying)return;
    data.verifying=true;data.selectedOpen=null;String selected=data.selectedId;long owner=++generation;state.setValue(data);
    repo.openShift(key,selected).whenComplete((open,error)->ui.post(()->{
      if(closed||owner!=generation)return;
      if(key==null||!key.equals(repo.sessionKey())){sessionChanged();return;}
      data.verifying=false;
      if(error!=null||open==null){data.selectedOpen=null;data.error="Unable to verify the employee's current shift. Refresh to try again.";}
      else data.selectedOpen=open;
      state.setValue(data);
      if(refreshAfterVerify){refreshAfterVerify=false;refresh();}
    }));
  }
  public boolean mutate(String operation,String id,com.google.gson.JsonObject body){
    if(closed||key==null||data.busy||data.loading||data.verifying||data.selectedId==null||data.selectedOpen==null)return false;
    if(("clock-in".equals(operation)||"clock-out".equals(operation))
        &&(data.selectedOpen==null||data.selectedOpen!= "clock-out".equals(operation)))return false;
    data.busy=true;data.error="";data.selectedOpen=null;long ticket=++generation;state.setValue(data);
    repo.mutate(key,operation,id,body).whenComplete((unused,error)->ui.post(()->{
      if(closed||ticket!=generation)return;
      if(key==null||!key.equals(repo.sessionKey())){sessionChanged();return;}
      data.busy=false;
      if(error!=null){
        Throwable failure=error;
        while(failure instanceof java.util.concurrent.CompletionException&&failure.getCause()!=null)failure=failure.getCause();
        int status=failure instanceof dev.techlabs.staffplatform.shared.network.ApiFailure
            ?((dev.techlabs.staffplatform.shared.network.ApiFailure)failure).status:0;
        reconciliationMessage=status==409?"Attendance changed or overlaps an existing shift. Inspect current records and audit before retrying."
            :status==400?"The server rejected the attendance values. Review the dates and reason."
            :"Update could not be confirmed. Inspect attendance and audit before trying again; it was not retried.";
      } else reconciliationMessage="Attendance update saved.";
      data.error=reconciliationMessage;
      refreshAfterVerify=true;verifyEmployee();
    }));
    return true;
  }
  public void showAudit(String id,int page){
    if(closed||key==null||data.busy||data.loading||data.verifying)return;
    data.busy=true;data.auditText=null;data.auditId=id;data.auditPage=page;long ticket=++generation;state.setValue(data);
    repo.audit(key,id,page).whenComplete((audit,error)->ui.post(()->{
      if(closed||ticket!=generation)return;
      if(key==null||!key.equals(repo.sessionKey())){sessionChanged();return;}
      data.busy=false;
      if(error!=null)data.error="Audit history could not be loaded.";
      else data.auditText=audit.toString();
      state.setValue(data);
    }));
  }
  public void auditHandled(){data.auditText=null;}
  public void selectDate(LocalDate selected){
    if(selected==null||data.loading||data.busy||data.verifying)return;date=selected;page=0;refresh();
  }
  public void page(int delta){
    if(data.loading||data.busy||data.verifying||data.snapshot==null)return;
    int next=page+delta;if(next<0||(long)next*data.snapshot.size>=data.snapshot.count)return;
    page=next;refresh();
  }
  public void refresh(){
    if(closed||key==null||data.loading||data.busy||data.verifying)return;
    data.loading=true;if(reconciliationMessage==null)data.error="";long ticket=++generation;state.setValue(data);
    repo.load(key,date,page).whenComplete((snapshot,error)->ui.post(()->{
      if(closed||ticket!=generation)return;
      if(key==null||!key.equals(repo.sessionKey())){sessionChanged();return;}
      data.loading=false;
      if(error!=null||snapshot==null){
        data.selectedOpen=null;
        data.error="Attendance could not be loaded. "+(data.snapshot==null?"":"Displayed records are from an earlier load. ")
            +"Check your connection and refresh.";
      }
      else{data.snapshot=snapshot;date=snapshot.date;page=snapshot.page;
        if(reconciliationMessage!=null){data.error=reconciliationMessage;reconciliationMessage=null;}}
      state.setValue(data);
      if(error==null&&snapshot!=null&&data.selectedId!=null&&data.selectedOpen==null)verifyEmployee();
    }));
  }
  @Override protected void onCleared(){closed=true;generation++;data.snapshot=null;try{subscription.close();}catch(Exception ignored){}}
}
