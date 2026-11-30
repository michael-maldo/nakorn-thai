package dev.techlabs.staffplatform.features.restaurantscheduling;
import androidx.arch.core.executor.*;
import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.concurrent.*;
import org.junit.*;
import static org.junit.Assert.*;

public class RestaurantSchedulingViewModelTest {
  static class Fake implements RestaurantSchedulingRepository {
    String key="admin"; Runnable listener=()->{}; int reads,writes; String method,path; JsonObject body;
    CompletableFuture<RestaurantSchedulingApi.Snapshot> next;
    public String sessionKey(){return key;}
    public AutoCloseable observeSession(Runnable r){listener=r;return ()->{};}
    public CompletableFuture<RestaurantSchedulingApi.Snapshot> load(String k){reads++;return result();}
    public CompletableFuture<RestaurantSchedulingApi.Snapshot> mutate(String k,String m,String p,JsonObject b){writes++;method=m;path=p;body=b;return result();}
    CompletableFuture<RestaurantSchedulingApi.Snapshot> result(){return next==null?CompletableFuture.completedFuture(SchedulingFixtures.snapshot()):next;}
    void revoke(){key=null;listener.run();}
  }
  Fake repo; RestaurantSchedulingViewModel vm;
  @Before public void setup(){
    ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor(){
      public void executeOnDiskIO(Runnable r){r.run();}public void postToMainThread(Runnable r){r.run();}public boolean isMainThread(){return true;}
    });
    repo=new Fake();
  }
  void start(){vm=new RestaurantSchedulingViewModel(repo,Runnable::run);}
  @After public void cleanup(){if(vm!=null)vm.onCleared();ArchTaskExecutor.getInstance().setDelegate(null);}
  void window(){vm.editWindow(null);vm.change("opens","17:00");vm.change("closes","01:00");}
  @Test public void startsLoadingUntilAuthoritativeReadCompletes(){
    repo.next=new CompletableFuture<>();start();assertTrue(vm.current().busy);assertNull(vm.current().schedule);
    repo.next.complete(SchedulingFixtures.snapshot());assertFalse(vm.current().busy);assertEquals("Australia/Melbourne",vm.current().timezone);
  }
  @Test public void failedReadDoesNotEnableEditing(){
    repo.next=new CompletableFuture<>();start();repo.next.completeExceptionally(new IOException("offline"));
    assertNull(vm.current().schedule);assertFalse(vm.current().busy);vm.editWindow(null);assertNull(vm.current().editor);
  }
  @Test public void unauthenticatedDoesNotReadOrWrite(){
    repo.key=null;start();vm.saveTimezone();vm.editWindow(null);assertEquals(0,repo.reads);assertEquals(0,repo.writes);assertFalse(vm.current().authorized);
  }
  @Test public void timezoneUpdateUsesIndependentVersionedPut(){
    start();vm.timezone("Pacific/Auckland");assertTrue(vm.current().dirty);vm.saveTimezone();
    assertEquals("PUT",repo.method);assertEquals("/settings",repo.path);assertEquals(3,repo.body.get("version").getAsLong());
  }
  @Test public void invalidTimezoneNeverWrites(){
    start();vm.timezone("Bad/Zone");vm.saveTimezone();assertEquals(0,repo.writes);assertTrue(vm.current().message.contains("IANA"));
  }
  @Test public void newOvernightWindowUsesPostWithoutIdOrVersion(){
    start();window();vm.saveEditor();assertEquals("POST",repo.method);assertEquals("/hours",repo.path);
    assertEquals("01:00:00",repo.body.get("closesAt").getAsString());assertFalse(repo.body.has("version"));assertFalse(vm.current().dirty);
  }
  @Test public void editPreservesSecondsActiveOrderAndVersion(){
    start();vm.editWindow(vm.current().schedule.hours.get(0));vm.change("active","false");vm.change("order","2");vm.saveEditor();
    assertEquals("PUT",repo.method);assertEquals("/hours/"+SchedulingFixtures.WINDOW,repo.path);
    assertEquals("09:00:07",repo.body.get("opensAt").getAsString());assertFalse(repo.body.get("active").getAsBoolean());
    assertEquals(2,repo.body.get("displayOrder").getAsInt());assertEquals(4,repo.body.get("version").getAsLong());
  }
  @Test public void equalTimesKeepDraftWithoutWriting(){
    start();window();vm.change("closes","17:00");vm.saveEditor();assertEquals(0,repo.writes);assertEquals("17:00",vm.current().draft.get("closes"));assertTrue(vm.current().dirty);
  }
  @Test public void malformedTimesAndOverflowOrderDoNotWrite(){
    start();window();vm.change("order","2147483648");vm.saveEditor();assertEquals(0,repo.writes);
    vm.change("order","0");vm.change("opens","25:00");vm.saveEditor();assertEquals(0,repo.writes);
  }
  @Test public void deleteUsesVersionQueryAndNoLocalOptimisticRemoval(){
    start();repo.next=new CompletableFuture<>();vm.remove(true,SchedulingFixtures.WINDOW,4);
    assertTrue(vm.current().busy);assertEquals(1,vm.current().schedule.hours.size());
    assertEquals("DELETE",repo.method);assertEquals("/hours/"+SchedulingFixtures.WINDOW+"?version=4",repo.path);
  }
  @Test public void addClosedDatePreservesLocalDateAndReason(){
    start();vm.editClosure(null);vm.change("date","2026-10-04");vm.change("reason","Holiday");vm.saveEditor();
    assertEquals("/closed-dates",repo.path);assertEquals("POST",repo.method);assertEquals("2026-10-04",repo.body.get("closedDate").getAsString());
  }
  @Test public void editAndRemoveClosedDateUseRecordVersion(){
    start();vm.editClosure(vm.current().schedule.closedDates.get(0));vm.change("reason","Updated");vm.saveEditor();
    assertEquals("PUT",repo.method);assertEquals(5,repo.body.get("version").getAsLong());
    vm.remove(false,SchedulingFixtures.CLOSURE,5);assertEquals("DELETE",repo.method);assertTrue(repo.path.endsWith("?version=5"));
  }
  @Test public void invalidLocalDateKeepsDraft(){
    start();vm.editClosure(null);vm.change("date","2026-02-30");vm.saveEditor();assertEquals(0,repo.writes);assertNotNull(vm.current().editor);
  }
  @Test public void cancelRestoresTimezoneAndDiscardsEditorWithoutIo(){
    start();vm.timezone("Pacific/Auckland");window();vm.discard();assertFalse(vm.current().dirty);assertEquals("Australia/Melbourne",vm.current().timezone);assertEquals(0,repo.writes);
  }
  @Test public void duplicateMutationsAndLoadsArePrevented(){
    start();window();repo.next=new CompletableFuture<>();vm.saveEditor();vm.saveEditor();vm.load();vm.remove(true,SchedulingFixtures.WINDOW,4);
    assertEquals(1,repo.writes);assertEquals(1,repo.reads);
  }
  @Test public void validationFailureRetainsDraftAndAllowsCorrection(){
    start();window();repo.next=new CompletableFuture<>();vm.saveEditor();repo.next.completeExceptionally(new ApiFailure(400,"invalid"));
    assertFalse(vm.current().reloadRequired);assertEquals("17:00",vm.current().draft.get("opens"));assertTrue(vm.current().message.contains("rejected"));
  }
  @Test public void conflictRequiresReloadBeforeMoreMutations(){
    start();window();repo.next=new CompletableFuture<>();vm.saveEditor();repo.next.completeExceptionally(new ApiFailure(409,"conflict"));
    assertTrue(vm.current().reloadRequired);vm.saveEditor();assertEquals(1,repo.writes);assertTrue(vm.current().dirty);
  }
  @Test public void uncertainMutationNeverAutomaticallyRetries(){
    start();window();repo.next=new CompletableFuture<>();vm.saveEditor();repo.next.completeExceptionally(new IOException("response lost"));
    assertTrue(vm.current().reloadRequired);vm.saveEditor();assertEquals(1,repo.writes);assertTrue(vm.current().message.contains("may have completed"));
  }
  @Test public void reloadAdoptsAuthoritativeSnapshotAndClearsDraft(){
    start();window();vm.load();assertFalse(vm.current().dirty);assertEquals(2,repo.reads);
  }
  @Test public void sessionRevocationDuringLoadRejectsLateData(){
    repo.next=new CompletableFuture<>();start();repo.revoke();repo.next.complete(SchedulingFixtures.snapshot());
    assertFalse(vm.current().authorized);assertNull(vm.current().schedule);
  }
  @Test public void sessionChangeDuringSaveRejectsLateResult(){
    start();window();repo.next=new CompletableFuture<>();vm.saveEditor();repo.key="different-admin";repo.listener.run();
    repo.next.complete(SchedulingFixtures.snapshot());assertNull(vm.current().schedule);assertTrue(vm.current().draft.isEmpty());
  }
  @Test public void sessionExpiredResponseClearsProtectedContent(){
    start();repo.next=new CompletableFuture<>();vm.load();repo.next.completeExceptionally(new ApiFailure(401,"expired"));
    assertNull(vm.current().schedule);assertFalse(vm.current().authorized);
  }
  @Test public void sectionsAndDraftAreViewModelOwnedForRotation(){
    start();window();vm.toggleSection(1);RestaurantSchedulingState recreatedObserver=vm.current();
    assertEquals("17:00",recreatedObserver.draft.get("opens"));assertFalse(recreatedObserver.expanded.contains(1));
  }
  @Test public void clearedViewModelRejectsPendingResponse(){
    repo.next=new CompletableFuture<>();start();vm.onCleared();repo.next.complete(SchedulingFixtures.snapshot());assertNull(vm.current().schedule);
  }
}
