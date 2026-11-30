package dev.techlabs.staffplatform.features.homepage;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.*;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;

/** An ordered draft is retained across rotation and scoped to one verified ADMIN incarnation. */
public final class HomePageViewModel extends ViewModel {
  private final HomePageRepository repo;
  private final Executor ui;
  private final AutoCloseable subscription;
  private final MutableLiveData<HomePageState> state=new MutableLiveData<>();
  private HomePageApi.Snapshot baseline;
  private List<String> selected=new ArrayList<>();
  private String key,message="",website;
  private boolean loading,saving,opening,needsReload,closed;
  private long generation;
  public static ViewModelProvider.Factory factory(Application app){
    return new ViewModelProvider.Factory(){
      @Override public <T extends ViewModel>T create(Class<T> type){
        Handler h=new Handler(Looper.getMainLooper());
        return type.cast(new HomePageViewModel(((StaffPlatformApplication)app).homePage(),h::post));
      }
    };
  }
  public HomePageViewModel(HomePageRepository repo,Executor ui){
    this.repo=repo;this.ui=ui;key=repo.sessionKey();
    subscription=repo.observeSession(()->ui.execute(this::sessionChanged));publish();load();
  }
  public LiveData<HomePageState> state(){return state;}
  public HomePageState current(){return state.getValue();}
  private boolean authorized(){return key!=null&&key.equals(repo.sessionKey());}
  private void publish(){state.setValue(new HomePageState(authorized(),loading,saving,opening,needsReload,baseline,selected,message,website));}
  private void sessionChanged(){
    if(closed||authorized())return;
    generation++;key=null;baseline=null;selected.clear();loading=saving=opening=false;website=null;
    message="Session changed. Sign in again.";publish();
  }
  private boolean valid(long ticket){
    if(closed||ticket!=generation)return false;
    if(!authorized()){sessionChanged();return false;}return true;
  }
  public void load(){
    if(closed||!authorized()||loading||saving||opening||current().dirty)return;
    loading=true;message="";long ticket=++generation;publish();
    repo.load(key).whenComplete((data,error)->ui.execute(()->{
      if(!valid(ticket))return;loading=false;
      if(error!=null||data==null){fail(error,false);return;}
      baseline=data;selected=new ArrayList<>(data.ids);needsReload=false;message="";publish();
    }));
  }
  public void select(String id,boolean checked){
    if(!current().editable())return;
    boolean known=false;for(HomePageApi.Choice c:baseline.choices)if(c.id.equals(id))known=true;
    if(!known)return;
    if(checked&&!selected.contains(id)&&selected.size()<20)selected.add(id);
    if(!checked)selected.remove(id);
    message="";publish();
  }
  public void move(int index,int direction){
    if(!current().editable()||(direction!=-1&&direction!=1)||index<0||index>=selected.size()
        ||index+direction<0||index+direction>=selected.size())return;
    Collections.swap(selected,index,index+direction);message="";publish();
  }
  public void cancel(){
    if(loading||saving||opening||baseline==null)return;
    selected=new ArrayList<>(baseline.ids);message=needsReload?"Refresh settings before editing or saving again.":"";publish();
  }
  public void save(){
    if(!current().canSave())return;
    saving=true;message="";long ticket=++generation;List<String> request=new ArrayList<>(selected);publish();
    repo.save(key,baseline,request).whenComplete((data,error)->ui.execute(()->{
      if(!valid(ticket))return;saving=false;
      if(error!=null||data==null){fail(error,true);return;}
      baseline=data;selected=new ArrayList<>(data.ids);needsReload=false;
      message="Home page collections saved.";publish();
    }));
  }
  public void openWebsite(){
    if(!current().editable())return;
    opening=true;website=null;message="";long ticket=++generation;publish();
    repo.website(key).whenComplete((value,error)->ui.execute(()->{
      if(!valid(ticket))return;opening=false;
      if(error!=null){fail(error,false);return;}
      try{
        URI uri=URI.create(value==null?"":value.trim());
        if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null
            ||uri.getRawQuery()!=null||uri.getRawFragment()!=null)throw new IllegalArgumentException();
        website=uri.toString();
      }catch(RuntimeException invalid){message="Set a valid HTTPS business website URL in Business Settings to view the home page.";}
      publish();
    }));
  }
  public void websiteHandled(){website=null;publish();}
  private void fail(Throwable error,boolean write){
    while(error instanceof CompletionException&&error.getCause()!=null)error=error.getCause();
    int status=error instanceof ApiFailure?((ApiFailure)error).status:0;
    if(status==401||status==403){generation++;key=null;baseline=null;selected.clear();website=null;message="Session expired or access was denied. Sign in again.";publish();return;}
    if(write&&(status==409||status==0||status>=500))needsReload=true;
    message=status==409?"These settings changed elsewhere. Refresh before saving again."
        :write&&(status==0||status>=500)?"Save outcome is uncertain. Refresh before trying again."
        :error instanceof java.io.IOException&&error.getMessage()!=null&&error.getMessage().contains("response is invalid")
            ?error.getMessage()
        :status>0?"Home page request failed (HTTP "+status+"). Check settings and try again."
        :"Home page service unavailable. Check your connection and refresh.";
    publish();
  }
  @Override protected void onCleared(){closed=true;generation++;try{subscription.close();}catch(Exception ignored){}}
}
