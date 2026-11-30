package dev.techlabs.staffplatform.features.reservations;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.*;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

public final class ReservationsViewModel extends ViewModel {
  public static final class State {
    public String timezone, message="";
    public LocalDate date;
    public List<Reservation> rows=Collections.emptyList();
    public boolean loading, writing, ready, blocked;
    public Map<String,String> notes=new HashMap<>();
  }
  private final ReservationRepository repo;
  private final Handler ui=new Handler(Looper.getMainLooper());
  private final MutableLiveData<State> live=new MutableLiveData<>();
  private final State data=new State();
  private final AutoCloseable subscription;
  private String key;
  private long generation;
  private boolean closed, savedPendingRefresh;
  public static ViewModelProvider.Factory factory(Application app) {
    return new ViewModelProvider.Factory() {
      @Override public <T extends ViewModel>T create(Class<T> type) {
        return type.cast(new ReservationsViewModel(new ReservationRepository(
            ((StaffPlatformApplication)app).sessions())));
      }
    };
  }
  public ReservationsViewModel(ReservationRepository repo) {
    this.repo=repo;key=repo.key();subscription=repo.observe(()->ui.post(this::sessionChanged));
    publish();initialize();
  }
  public LiveData<State> state(){return live;}
  private void publish(){live.setValue(data);}
  private boolean valid(long ticket) {
    if(closed || ticket!=generation)return false;
    if(key==null || !key.equals(repo.key())){sessionChanged();return false;}
    return true;
  }
  private void sessionChanged() {
    if(closed || key!=null && key.equals(repo.key()))return;
    generation++;key=null;data.rows=Collections.emptyList();data.notes.clear();
    data.ready=false;data.loading=false;data.writing=false;data.blocked=true;
    data.message="Session changed. Sign in again.";publish();
  }
  public void initialize() {
    if(closed || key==null || data.loading || data.writing)return;
    data.loading=true;data.message="";long ticket=++generation;publish();
    repo.timezone(key).whenComplete((zone,error)->ui.post(()->{
      if(!valid(ticket))return;data.loading=false;
      if(error!=null){data.message="Reservation availability could not be loaded. Retry.";publish();return;}
      data.timezone=zone;if(data.date==null)data.date=LocalDate.now(ZoneId.of(zone));
      load();
    }));
  }
  public void selectDate(LocalDate date) {
    if(date==null || data.writing || date.equals(data.date))return;
    data.date=date;data.rows=Collections.emptyList();data.notes.clear();data.ready=false;
    data.blocked=true;data.loading=false;generation++;load();
  }
  public void load() {
    if(closed || key==null || data.timezone==null || data.date==null || data.loading || data.writing)return;
    data.loading=true;data.message="";LocalDate date=data.date;long ticket=++generation;publish();
    repo.load(key,date).whenComplete((rows,error)->ui.post(()->{
      if(!valid(ticket) || !date.equals(data.date))return;data.loading=false;
      if(error!=null){data.ready=false;data.blocked=true;data.message="Booking requests could not be loaded. "
          +(data.rows.isEmpty()?"":"Displayed bookings may be out of date. ")
          +"Refresh bookings to try again.";publish();return;}
      data.rows=rows;data.ready=true;data.blocked=false;data.notes.clear();
      data.message=savedPendingRefresh?"Booking update saved.":"";savedPendingRefresh=false;publish();
    }));
  }
  public void note(String id,String note){ if(!data.writing)data.notes.put(id,note); }
  public void update(Reservation row,String status) {
    if(data.writing || data.loading || !data.ready || data.blocked || !data.rows.contains(row))return;
    String note=data.notes.getOrDefault(row.id,row.staffNote==null?"":row.staffNote);
    if(note.length()>500 || !row.actions().contains(status))return;
    data.writing=true;data.message="";long ticket=++generation;publish();
    repo.update(key,row,status,note).whenComplete((unused,error)->ui.post(()->{
      if(!valid(ticket))return;data.writing=false;
      if(error!=null) {
        Throwable e=error;while(e instanceof CompletionException && e.getCause()!=null)e=e.getCause();
        int code=e instanceof ApiFailure?((ApiFailure)e).status:0;
        data.blocked=true;
        data.message=code==409?"Booking changed on another terminal. Refresh before saving."
            :"Update may not have completed. Refresh bookings before trying again.";
        publish();return;
      }
      savedPendingRefresh=true;data.blocked=true;load();
    }));
  }
  @Override protected void onCleared(){closed=true;generation++;data.rows=Collections.emptyList();data.notes.clear();try{subscription.close();}catch(Exception ignored){}}
}
