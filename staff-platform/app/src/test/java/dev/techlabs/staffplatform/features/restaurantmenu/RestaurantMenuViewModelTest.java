package dev.techlabs.staffplatform.features.restaurantmenu;
import androidx.arch.core.executor.*;
import com.google.gson.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.util.concurrent.*;
import org.junit.*;
import static org.junit.Assert.*;
import static dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuApi.*;
public class RestaurantMenuViewModelTest{
  FakeMenuRepository repo;RestaurantMenuViewModel vm;
  @Before public void setup(){ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor(){public void executeOnDiskIO(Runnable r){r.run();}public void postToMainThread(Runnable r){r.run();}public boolean isMainThread(){return true;}});repo=new FakeMenuRepository();}
  void start(){vm=new RestaurantMenuViewModel(repo,Runnable::run);}
  @After public void cleanup(){if(vm!=null)vm.onCleared();ArchTaskExecutor.getInstance().setDelegate(null);}
  void open(){vm.openItem(FakeMenuRepository.ITEM);}
  @Test public void nullableDescriptionsLoadAndEnableCreateForAdmin(){
    repo.menu.getAsJsonArray("items").get(0).getAsJsonObject().add("description",JsonNull.INSTANCE);
    start();assertNotNull(vm.current().catalog);assertTrue(vm.current().canCreate());
    vm.openItem(null);assertEquals("item",vm.current().kind);assertEquals(0,repo.writes);
  }
  @Test public void optionalGroupsUnavailableKeepsCreateEnabledAndOptionsBlocked(){
    repo=new FakeMenuRepository(){
      @Override public CompletableFuture<RestaurantMenuRepository.Catalog> load(String key){
        return CompletableFuture.completedFuture(new RestaurantMenuRepository.Catalog(menu,collections,null,"Options unavailable: GET /api/staff/menu/option-groups returned HTTP 503."));
      }
    };
    start();assertTrue(vm.current().canCreate());assertTrue(vm.current().message.contains("option-groups"));
    open();vm.child("newGroup",null,null);assertEquals("item",vm.current().kind);assertEquals(0,repo.writes);
  }
  @Test public void missingCategoriesKeepsCreateDisabledWithoutInventingCategory(){
    repo.menu.add("categories",new JsonArray());start();assertFalse(vm.current().canCreate());
    vm.openItem(null);assertNull(vm.current().kind);assertEquals(0,repo.writes);
  }
  @Test public void createStaysDisabledDuringLoadAndWithoutSession(){
    repo.pendingLoad=new CompletableFuture<>();start();assertFalse(vm.current().canCreate());
    repo.pendingLoad.complete(repo.catalog());assertTrue(vm.current().canCreate());repo.revoke();assertFalse(vm.current().canCreate());
  }
  @Test public void failedRequiredDataKeepsCreateDisabledWithActionableEndpoint(){
    repo.pendingLoad=new CompletableFuture<>();start();
    repo.pendingLoad.completeExceptionally(new MenuResponseException("api/staff/menu/collections","$[0].memberships","array"));
    assertFalse(vm.current().canCreate());assertTrue(vm.current().message.contains("/api/staff/menu/collections"));
    assertTrue(vm.current().message.contains("$[0].memberships"));assertNull(vm.current().catalog);
  }
  @Test public void initialLoadingWaitsForAuthoritativeCatalog(){repo.pendingLoad=new CompletableFuture<>();start();assertTrue(vm.current().busy);repo.pendingLoad.complete(repo.catalog());assertFalse(vm.current().busy);assertEquals(1,vm.current().visible().size());}
  @Test public void loadFailureHasNoEditableCatalog(){repo.failLoad=true;start();assertNull(vm.current().catalog);vm.openItem(null);assertNull(vm.current().kind);}
  @Test public void unauthenticatedNeverReadsOrWrites(){repo.key=null;start();vm.openItem(null);vm.save();assertEquals(0,repo.reads);assertEquals(0,repo.writes);}
  @Test public void searchAndFilterCountMatchVisibleItems(){start();vm.query("curries");assertEquals(1,vm.current().visible().size());vm.status("DRAFT");assertEquals(0,vm.current().visible().size());}
  @Test public void optionsSectionLoadsAssignmentsWithoutChangingDraft(){start();open();assertEquals("overview",vm.current().section);assertTrue(vm.current().assignments.isEmpty());vm.section("options");assertEquals("item",vm.current().kind);assertEquals(1,vm.current().assignments.size());assertFalse(vm.current().dirty);}
  @Test public void editSaveRefreshesServerVersionAndClearsDirty(){start();open();vm.change("name","Changed");assertTrue(vm.current().dirty);vm.save();assertEquals("PUT",repo.method);assertEquals("/items/"+FakeMenuRepository.ITEM,repo.path);assertFalse(vm.current().dirty);assertEquals(5,vm.current().draft.get("version").getAsLong());}
  @Test public void createItemReturnsToNewSavedDetails(){start();vm.openItem(null);vm.change("name","New");vm.change("slug","new-item");vm.change("description","New description");vm.save();assertEquals("POST",repo.method);assertNotNull(vm.current().itemId);assertFalse(repo.body.has("version"));}
  @Test public void failedSaveRetainsDraftAndRequiresRefresh(){start();open();repo.failWrite=true;vm.change("description","Draft");vm.save();assertEquals("Draft",value(vm.current().draft,"description"));assertTrue(vm.current().needsReload);assertTrue(vm.current().dirty);vm.save();assertEquals(1,repo.writes);}
  @Test public void conflictBlocksAutomaticRetry(){start();open();repo.failure=new ApiFailure(409,"conflict");vm.change("name","Draft");vm.save();assertTrue(vm.current().needsReload);assertTrue(vm.current().message.contains("slug"));vm.save();assertEquals(1,repo.writes);}
  @Test public void validationErrorPreservesDraftForCorrection(){start();open();repo.failure=new ApiFailure(400,"invalid");vm.change("name","Draft");vm.save();assertFalse(vm.current().needsReload);assertTrue(vm.current().dirty);}
  @Test public void invalidPriceDoesNotWrite(){start();open();vm.change("prices/0/amount","1.001");vm.save();assertEquals(0,repo.writes);assertTrue(vm.current().dirty);}
  @Test public void cancelRestoresLoadedValuesWithoutWrite(){start();open();vm.change("name","Draft");vm.cancel();assertEquals("Fixture curry",value(vm.current().draft,"name"));assertFalse(vm.current().dirty);assertEquals(0,repo.writes);}
  @Test public void cancelAfterUncertainFailureCanDiscardWithoutWrite(){start();open();repo.failWrite=true;vm.change("name","Draft");vm.save();vm.cancel();assertFalse(vm.current().dirty);assertEquals("Fixture curry",value(vm.current().draft,"name"));assertEquals(1,repo.writes);}
  @Test public void duplicateSaveIsPrevented(){start();open();repo.pendingWrite=new CompletableFuture<>();vm.change("name","Draft");vm.save();vm.save();vm.load();assertEquals(1,repo.writes);}
  @Test public void revocationDuringLoadRejectsLateCatalog(){repo.pendingLoad=new CompletableFuture<>();start();repo.revoke();repo.pendingLoad.complete(repo.catalog());assertFalse(vm.current().authorized);assertNull(vm.current().catalog);}
  @Test public void revocationDuringSaveRejectsLateResult(){start();open();repo.pendingWrite=new CompletableFuture<>();vm.change("name","Draft");vm.save();repo.revoke();repo.pendingWrite.complete(new JsonObject());assertNull(vm.current().catalog);assertNull(vm.current().draft);}
  @Test public void sessionExpiredResponseClearsProtectedCatalog(){start();open();repo.failure=new ApiFailure(401,"expired");vm.change("name","Draft");vm.save();assertFalse(vm.current().authorized);assertNull(vm.current().catalog);}
  @Test public void archiveUsesVersionedDeleteAndCanBeRestoredThroughStatus(){start();open();vm.remove("/items/"+FakeMenuRepository.ITEM,4);assertEquals("DELETE",repo.method);assertTrue(repo.path.endsWith("?version=4"));assertEquals("ARCHIVED",value(vm.current().draft,"status"));vm.change("status","PUBLISHED");vm.save();assertEquals("PUBLISHED",value(vm.current().draft,"status"));}
  @Test public void collectionMetadataAndOrderSaveSeparately(){start();vm.openCollection(FakeMenuRepository.COLLECTION);vm.change("displayOrder","3");vm.save();assertEquals("/collections/"+FakeMenuRepository.COLLECTION,repo.path);assertEquals(3,repo.body.get("displayOrder").getAsInt());}
  @Test public void createCollectionUsesBackendTimezoneNotDeviceTimezone(){start();vm.openCollection(null);assertEquals("Australia/Melbourne",value(vm.current().draft,"timezone"));vm.change("name","New collection");vm.change("slug","new-collection");vm.save();assertEquals("POST",repo.method);assertNotNull(vm.current().collectionId);}
  @Test public void collectionScheduleUsesLocalOvernightValues(){start();vm.openCollection(FakeMenuRepository.COLLECTION);vm.child("schedule",null,null);vm.change("startTime","17:00:07");vm.change("endTime","01:00:03");vm.save();assertTrue(repo.path.endsWith("/schedules"));assertEquals("01:00:03",value(repo.body,"endTime"));}
  @Test public void collectionPlacementAndMembershipUseTheirOwnOperations(){start();vm.openCollection(FakeMenuRepository.COLLECTION);vm.child("placement",null,null);vm.save();assertTrue(repo.path.endsWith("/categories"));vm.child("membership",null,null);vm.change("itemId",FakeMenuRepository.ITEM);vm.change("priceOverrideMinor","1590");vm.save();assertTrue(repo.path.endsWith("/items/"+FakeMenuRepository.ITEM));assertEquals(1590,repo.body.get("priceOverrideMinor").getAsLong());}
  @Test public void existingOptionAssignmentPreservesGroupAndAssignmentVersions(){start();open();vm.child("assignment",repo.assigned.get(0).getAsJsonObject(),FakeMenuRepository.GROUP);vm.change("prices/0/amount","3.25");vm.save();assertEquals(3,repo.body.get("groupVersion").getAsLong());assertEquals(1,repo.body.get("version").getAsLong());assertEquals(325,repo.body.getAsJsonArray("prices").get(0).getAsJsonObject().get("priceDeltaMinor").getAsLong());}
  @Test public void newGroupCreatesAndAssignsChoicesInOneExistingRequest(){start();open();vm.child("newGroup",null,null);vm.change("name","Group");vm.change("code","new-group");vm.change("options/0/name","Choice");vm.change("options/0/code","choice");vm.change("options/0/amount","0.10");vm.save();assertTrue(repo.path.endsWith("/option-groups"));assertEquals(10,repo.body.getAsJsonArray("options").get(0).getAsJsonObject().get("priceDeltaMinor").getAsLong());}
  @Test public void sharedChoiceEditingDoesNotSendItemPrices(){start();open();JsonObject choice=repo.groups.get(0).getAsJsonObject().getAsJsonArray("options").get(0).getAsJsonObject();vm.child("choice",choice,FakeMenuRepository.GROUP);vm.change("name","Renamed");vm.save();assertFalse(repo.body.has("prices"));assertTrue(repo.path.contains("/options/"));}
  @Test public void imageSelectionIsDraftAndFailurePreservesSelection(){start();open();vm.child("image",null,null);vm.imageSelected("content://fixture/image");repo.failWrite=true;vm.upload(new byte[]{1},"image/png");assertEquals(1,repo.uploads);assertEquals("content://fixture/image",vm.current().imageUri);assertTrue(vm.current().needsReload);}
  @Test public void revokedWhilePreparingImageNeverUploads(){start();open();vm.child("image",null,null);vm.imageSelected("content://fixture/image");CompletableFuture<MenuImageFiles.Upload> pending=new CompletableFuture<>();vm.uploadPrepared(pending);repo.revoke();pending.complete(new MenuImageFiles.Upload(new byte[]{1},"image/png"));assertEquals(0,repo.uploads);}
  @Test public void noExistingImageOrFileCannotUpload(){start();open();vm.child("image",null,null);vm.upload(null,null);assertEquals(0,repo.uploads);}
  @Test public void filtersAndDraftRemainInViewModelAcrossObserverRecreation(){start();vm.query("Curries");vm.status("all");open();vm.change("name","Draft");RestaurantMenuState restored=vm.current();assertEquals("Curries",restored.query);assertEquals("all",restored.status);assertEquals("Draft",value(restored.draft,"name"));}
  @Test public void sectionChangeRejectsDirtyDraftUntilExplicitDiscard(){start();open();vm.change("name","Draft");vm.section("pricing");assertEquals("overview",vm.current().section);assertEquals("Draft",value(vm.current().draft,"name"));vm.discardToSection("pricing");assertEquals("pricing",vm.current().section);assertEquals("Fixture curry",value(vm.current().draft,"name"));assertFalse(vm.current().dirty);assertEquals(0,repo.writes);}
  @Test public void independentTabSearchesRemainAfterSwitching(){start();vm.query("curry");vm.tab(1);vm.query("dinner");vm.tab(0);assertEquals("curry",vm.current().query);vm.tab(1);assertEquals("dinner",vm.current().query);}
  @Test public void createdItemOpensOptionsAndLoadsAssignments(){start();vm.openItem(null);vm.change("name","New");vm.change("slug","new");vm.change("description","Description");vm.save();assertEquals("options",vm.current().section);assertFalse(vm.current().dirty);assertEquals(1,repo.writes);}
  @Test public void childCancelReturnsToItsSectionWithoutWrite(){start();open();vm.section("options");vm.child("newGroup",null,null);vm.change("name","Draft extras");vm.cancel();assertEquals("item",vm.current().kind);assertEquals("options",vm.current().section);assertFalse(vm.current().dirty);assertEquals(0,repo.writes);}
  @Test public void invalidPriceMapsInlineErrorAndCorrectionClearsIt(){start();open();vm.section("pricing");vm.change("prices/0/amount","1.001");vm.save();assertTrue(vm.current().errors.containsKey("prices/0/amount"));assertEquals(0,repo.writes);vm.change("prices/0/amount","1.00");assertTrue(vm.current().errors.isEmpty());vm.save();assertEquals(1,repo.writes);}
  void availability(){start();vm.openCollection(FakeMenuRepository.COLLECTION);vm.section("availability");}
  JsonObject collectionData(){return repo.collections.get(0).getAsJsonObject().getAsJsonObject("collection").getAsJsonObject("data");}
  @Test public void availabilityDateDraftSurvivesObserverRecreationAndCancelRestores(){
    availability();int revision=vm.current().formRevision;
    vm.availabilityEnabled("startsAt",true,revision);vm.availabilityDate("startsAt",java.time.LocalDate.of(2027,1,2),revision);
    vm.availabilityTime("startsAt",9,30,revision);
    assertTrue(vm.current().dirty);assertEquals("2027-01-01T22:30:00Z",value(vm.current().draft,"startsAt"));
    CollectionAvailabilityDates retained=vm.availabilityDates();
    androidx.lifecycle.Observer<RestaurantMenuState> observer=s->{};vm.state().observeForever(observer);vm.state().removeObserver(observer);
    assertSame(retained,vm.availabilityDates());vm.cancel();assertFalse(vm.current().dirty);
    assertFalse(vm.availabilityDates().get("startsAt").enabled);assertEquals(0,repo.writes);
  }
  @Test public void availabilityUsesRestaurantZoneRatherThanCollectionScheduleZone(){
    collectionData().addProperty("timezone","UTC");availability();int r=vm.current().formRevision;
    vm.availabilityEnabled("startsAt",true,r);vm.availabilityDate("startsAt",java.time.LocalDate.of(2027,1,2),r);vm.availabilityTime("startsAt",9,30,r);vm.save();
    assertEquals("2027-01-01T22:30:00Z",value(repo.body,"startsAt"));assertEquals("UTC",value(repo.body,"timezone"));assertEquals(2,repo.body.get("version").getAsInt());
  }
  @Test public void availabilityRangeErrorPreventsWriteAndPreservesLocalDraft(){
    collectionData().addProperty("startsAt","2027-01-01T12:30:00Z");collectionData().addProperty("endsAt","2027-01-02T12:30:00Z");
    availability();int r=vm.current().formRevision;vm.availabilityDate("endsAt",java.time.LocalDate.of(2026,12,31),r);vm.save();
    assertTrue(vm.current().errors.containsKey("endsAt"));assertEquals(0,repo.writes);assertTrue(vm.current().dirty);
    assertEquals(java.time.LocalDate.of(2026,12,31),vm.availabilityDates().get("endsAt").local.toLocalDate());
    vm.cancel();assertFalse(vm.current().dirty);
  }
  @Test public void availabilityGapPreventsSaveUntilCorrected(){
    collectionData().addProperty("startsAt","2026-10-02T16:30:00Z");availability();int r=vm.current().formRevision;
    vm.availabilityDate("startsAt",java.time.LocalDate.of(2026,10,4),r);vm.save();
    assertEquals(0,repo.writes);assertTrue(vm.current().errors.containsKey("startsAt"));
    vm.availabilityTime("startsAt",3,30,r);vm.save();assertEquals(1,repo.writes);
    assertEquals("2026-10-03T16:30:00Z",value(repo.body,"startsAt"));
  }
  @Test public void unchangedAvailabilityPrecisionSurvivesOtherEdits(){
    String original="2027-01-01T12:30:07.123456789Z";collectionData().addProperty("startsAt",original);
    availability();vm.change("dailyCutoffTime","22:00");vm.save();assertEquals(original,value(repo.body,"startsAt"));assertFalse(vm.current().dirty);
  }
  @Test public void disabledAvailabilitySerializesNullRestriction(){
    collectionData().addProperty("startsAt","2027-01-01T12:30:00Z");availability();
    vm.availabilityEnabled("startsAt",false,vm.current().formRevision);vm.save();
    assertTrue(repo.body.get("startsAt").isJsonNull());assertEquals(1,repo.writes);
  }
  @Test public void oldPickerResultCannotChangeDiscardedOrNewSessionDraft(){
    availability();int old=vm.current().formRevision;vm.availabilityEnabled("startsAt",true,old);vm.cancel();
    vm.availabilityDate("startsAt",java.time.LocalDate.of(2027,1,2),old);assertFalse(vm.current().dirty);
    repo.revoke();vm.availabilityEnabled("startsAt",true,old);assertNull(vm.availabilityDates());assertEquals(0,repo.writes);
  }
  @Test public void restaurantZoneReloadPreservesAuthoritativeInstant(){
    String original="2027-01-01T12:30:07.123456789Z";collectionData().addProperty("startsAt",original);availability();
    repo.collections.get(0).getAsJsonObject().addProperty("restaurantTimezone","Australia/Perth");vm.load();
    assertEquals("Australia/Perth",vm.availabilityDates().timezone);assertEquals(20,vm.availabilityDates().get("startsAt").local.getHour());
    assertEquals(original,value(vm.current().draft,"startsAt"));assertFalse(vm.current().dirty);
  }
  @Test public void pendingResultAfterClearedIsIgnored(){repo.pendingLoad=new CompletableFuture<>();start();vm.onCleared();repo.pendingLoad.complete(repo.catalog());assertNull(vm.current().catalog);}
}
