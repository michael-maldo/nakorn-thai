package dev.techlabs.staffplatform.features.homepage;

import androidx.arch.core.executor.*;
import com.google.gson.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import static org.junit.Assert.*;

public class HomePageViewModelTest {
  static String id(int n){return String.format(Locale.ROOT,"00000000-0000-0000-0000-%012d",n);}
  static HomePageApi.Snapshot snapshot(int count,int... selected)throws IOException{
    JsonObject root=new JsonObject();root.addProperty("version",4);JsonArray choices=new JsonArray(),ids=new JsonArray();
    for(int i=1;i<=count;i++){JsonObject c=new JsonObject();c.addProperty("id",id(i));c.addProperty("name","Collection "+i);c.addProperty("status",i==2?"DRAFT":"PUBLISHED");choices.add(c);}
    for(int i:selected)ids.add(id(i));root.add("collections",choices);root.add("collectionIds",ids);return HomePageApi.decode(root);
  }
  static final class Fake implements HomePageRepository {
    String key="admin";Runnable listener=()->{};int reads,writes;HomePageApi.Snapshot saved;JsonObject body;
    CompletableFuture<HomePageApi.Snapshot> pendingLoad,pendingSave;Throwable failure;String url="https://example.test/";
    Fake()throws IOException{saved=snapshot(3,2,1);}
    public String sessionKey(){return key;}
    public AutoCloseable observeSession(Runnable r){listener=r;return ()->{};}
    public CompletableFuture<HomePageApi.Snapshot> load(String expected){
      if(expected==null||!expected.equals(key))return CompletableFuture.failedFuture(new ApiFailure(401,"Denied"));
      reads++;if(pendingLoad!=null)return pendingLoad;
      if(failure!=null)return CompletableFuture.failedFuture(failure);
      return CompletableFuture.completedFuture(saved);
    }
    public CompletableFuture<HomePageApi.Snapshot> save(String expected,HomePageApi.Snapshot baseline,List<String> ids){
      if(expected==null||!expected.equals(key))return CompletableFuture.failedFuture(new ApiFailure(401,"Denied"));
      writes++;body=HomePageApi.update(baseline,ids);
      if(pendingSave!=null)return pendingSave;if(failure!=null)return CompletableFuture.failedFuture(failure);
      saved=new HomePageApi.Snapshot(baseline.version+1,ids,baseline.choices);
      return CompletableFuture.completedFuture(saved);
    }
    public CompletableFuture<String> website(String key){return CompletableFuture.completedFuture(url);}
    void revoke(){key=null;listener.run();}
  }
  Fake fake;HomePageViewModel vm;
  @Before public void setup()throws Exception{
    ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor(){public void executeOnDiskIO(Runnable r){r.run();}public void postToMainThread(Runnable r){r.run();}public boolean isMainThread(){return true;}});
    fake=new Fake();
  }
  void start(){vm=new HomePageViewModel(fake,Runnable::run);}
  @After public void cleanup(){if(vm!=null)vm.onCleared();ArchTaskExecutor.getInstance().setDelegate(null);}
  @Test public void loadsOrderedSelectionsAndChoices(){start();assertEquals(Arrays.asList(id(2),id(1)),vm.current().selected);assertEquals(3,vm.current().baseline.choices.size());assertFalse(vm.current().dirty);}
  @Test public void emptySelectionIsIntentionalAndSavable()throws Exception{
    fake.saved=snapshot(2);start();assertTrue(vm.current().selected.isEmpty());vm.select(id(1),true);vm.select(id(1),false);assertFalse(vm.current().dirty);
    vm.select(id(2),true);vm.save();vm.select(id(2),false);vm.save();assertEquals(0,fake.body.getAsJsonArray("collectionIds").size());
  }
  @Test public void selectingAppendsAndDuplicateIsIgnored(){start();vm.select(id(3),true);vm.select(id(3),true);assertEquals(Arrays.asList(id(2),id(1),id(3)),vm.current().selected);}
  @Test public void unknownIdCannotBeAdded(){start();vm.select(id(9),true);assertFalse(vm.current().dirty);}
  @Test public void deselectionAndCancelRestoreExactOrder(){start();vm.select(id(2),false);assertTrue(vm.current().dirty);vm.cancel();assertEquals(Arrays.asList(id(2),id(1)),vm.current().selected);assertFalse(vm.current().dirty);}
  @Test public void maximumTwentyAndReenableAfterRemoval()throws Exception{
    fake.saved=snapshot(21);start();for(int i=1;i<=21;i++)vm.select(id(i),true);assertEquals(20,vm.current().selected.size());
    vm.select(id(1),false);vm.select(id(21),true);assertEquals(20,vm.current().selected.size());assertEquals(id(21),vm.current().selected.get(19));
  }
  @Test public void adjacentMovesAndBoundaries(){start();vm.move(0,-1);vm.move(1,1);assertFalse(vm.current().dirty);vm.move(1,-1);assertEquals(Arrays.asList(id(1),id(2)),vm.current().selected);vm.move(0,1);assertFalse(vm.current().dirty);}
  @Test public void saveSerializesVersionAndOrderAndAdoptsServer(){start();vm.select(id(3),true);vm.move(2,-1);vm.save();assertEquals(1,fake.writes);assertEquals(4,fake.body.get("version").getAsInt());assertEquals(id(3),fake.body.getAsJsonArray("collectionIds").get(1).getAsString());assertFalse(vm.current().dirty);assertEquals(5,vm.current().baseline.version);}
  @Test public void failedSavePreservesDraftAndNoAutomaticRetry(){start();vm.select(id(3),true);fake.failure=new ApiFailure(400,"invalid");vm.save();assertTrue(vm.current().dirty);assertFalse(vm.current().needsReload);assertEquals(1,fake.writes);}
  @Test public void conflictBlocksSaveUntilRefresh(){start();vm.select(id(3),true);fake.failure=new ApiFailure(409,"conflict");vm.save();assertTrue(vm.current().needsReload);vm.save();assertEquals(1,fake.writes);vm.cancel();assertFalse(vm.current().dirty);assertTrue(vm.current().needsReload);fake.failure=null;vm.load();assertFalse(vm.current().needsReload);}
  @Test public void networkSaveFailureRequiresReloadWithoutLosingDraft(){start();vm.select(id(3),true);fake.failure=new IOException("offline");vm.save();assertTrue(vm.current().needsReload);assertEquals(3,vm.current().selected.size());vm.save();assertEquals(1,fake.writes);}
  @Test public void refreshCannotSilentlyDiscardDraft(){start();vm.select(id(3),true);vm.load();assertEquals(1,fake.reads);assertEquals(3,vm.current().selected.size());vm.cancel();vm.load();assertEquals(2,fake.reads);}
  @Test public void duplicateSavePrevented(){start();vm.select(id(3),true);fake.pendingSave=new CompletableFuture<>();vm.save();vm.save();assertTrue(vm.current().saving);assertEquals(1,fake.writes);}
  @Test public void loadingAndFailureNeverInventEmptySettings(){fake.pendingLoad=new CompletableFuture<>();start();assertTrue(vm.current().loading);fake.pendingLoad.completeExceptionally(new IOException("offline"));assertNull(vm.current().baseline);assertFalse(vm.current().canSave());}
  @Test public void unauthorizedCannotLoadOrSave(){fake.key=null;start();vm.select(id(1),true);vm.save();assertFalse(vm.current().authorized);assertEquals(0,fake.reads);assertEquals(0,fake.writes);}
  @Test public void revocationClearsDraftAndRejectsDelayedResponse(){fake.pendingLoad=new CompletableFuture<>();start();fake.revoke();fake.pendingLoad.complete(fake.saved);assertNull(vm.current().baseline);assertFalse(vm.current().authorized);}
  @Test public void revocationDuringSaveRejectsDelayedResponse(){start();vm.select(id(3),true);fake.pendingSave=new CompletableFuture<>();vm.save();fake.revoke();fake.pendingSave.complete(fake.saved);assertNull(vm.current().baseline);assertTrue(vm.current().selected.isEmpty());}
  @Test public void observersCanReattachWithoutLosingDraft(){start();vm.select(id(3),true);androidx.lifecycle.Observer<HomePageState> observer=s->{};vm.state().observeForever(observer);vm.state().removeObserver(observer);assertTrue(vm.current().dirty);assertEquals(id(3),vm.current().selected.get(2));}
  @Test public void configuredHttpsWebsiteOnly(){start();vm.openWebsite();assertEquals("https://example.test/",vm.current().website);vm.websiteHandled();fake.url="http://invalid.example/";vm.openWebsite();assertNull(vm.current().website);assertTrue(vm.current().message.contains("Business Settings"));}
  @Test public void malformedResponsesRejected(){
    for(String json:new String[]{"{}","[]","{\"version\":-1,\"collectionIds\":[],\"collections\":[]}",
        "{\"version\":1,\"collectionIds\":[\"bad\"],\"collections\":[]}",
        "{\"version\":1,\"collectionIds\":[\""+id(1)+"\",\""+id(1)+"\"],\"collections\":[]}"}){
      assertThrows(Exception.class,()->HomePageApi.decode(JsonParser.parseString(json).getAsJsonObject()));
    }
  }
  @Test public void rejectDuplicateAndTooManyIdsBeforeSerialization()throws Exception{
    HomePageApi.Snapshot baseline=snapshot(1);assertThrows(IllegalArgumentException.class,()->HomePageApi.update(baseline,Arrays.asList(id(1),id(1))));
    List<String> many=new ArrayList<>();for(int i=0;i<21;i++)many.add(id(i));assertThrows(IllegalArgumentException.class,()->HomePageApi.update(baseline,many));
  }
}
