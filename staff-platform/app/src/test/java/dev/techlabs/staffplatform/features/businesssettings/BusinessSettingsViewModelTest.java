package dev.techlabs.staffplatform.features.businesssettings;

import androidx.arch.core.executor.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import static org.junit.Assert.*;

public class BusinessSettingsViewModelTest {
  private FakeRepository repository;
  private BusinessSettingsViewModel vm;
  static Map<String, String> fields() {
    Map<String, String> fields = new LinkedHashMap<>();
    for (String key : BusinessSettingsApi.KEYS) fields.put(key, BusinessSettingsApi.text(key) ? "" : "false");
    fields.put("payAtRestaurantEnabled", "true");
    return fields;
  }
  static class FakeRepository implements BusinessSettingsRepository {
    String key = "verified-session";
    Runnable listener;
    int loads, saves;
    long savedVersion;
    Map<String, String> sent;
    CompletableFuture<BusinessSettingsApi.Snapshot> read = new CompletableFuture<>(), write = new CompletableFuture<>();
    public String sessionKey() { return key; }
    public AutoCloseable observeSession(Runnable r) { listener = r; return () -> listener = null; }
    public CompletableFuture<BusinessSettingsApi.Snapshot> load(String key) { loads++; return read; }
    public CompletableFuture<BusinessSettingsApi.Snapshot> save(String key, BusinessSettingsApi.Snapshot baseline, Map<String,String> fields) {
      saves++; savedVersion = baseline.version; sent = fields; return write;
    }
    void revoke() { key = null; listener.run(); }
  }
  @Before public void setup() {
    ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor() {
      public void executeOnDiskIO(Runnable task) { task.run(); }
      public void postToMainThread(Runnable task) { task.run(); }
      public boolean isMainThread() { return true; }
    });
    repository = new FakeRepository();
    vm = new BusinessSettingsViewModel(repository, Runnable::run);
  }
  @After public void cleanup() { vm.onCleared(); ArchTaskExecutor.getInstance().setDelegate(null); }
  private void loaded() { repository.read.complete(new BusinessSettingsApi.Snapshot(4, fields())); }
  @Test public void initialLoadingPreventsEditing() {
    assertTrue(vm.current().loading); assertFalse(vm.current().canSave);
    vm.change("businessWebsiteUrl", "https://example.test"); assertTrue(vm.current().fields.isEmpty());
    assertEquals(1, repository.loads);
  }
  @Test public void retrievalInitializesEveryFieldWithoutDirtyState() {
    loaded(); assertEquals(fields(), vm.current().fields);
    assertFalse(vm.current().loading); assertFalse(vm.current().dirty); assertFalse(vm.current().canSave);
  }
  @Test public void retrievalFailureOffersRetryWithoutEditableData() {
    repository.read.completeExceptionally(new IOException("Offline"));
    assertEquals("Offline", vm.current().message); assertFalse(vm.current().loading);
    assertFalse(vm.current().canSave); repository.read = new CompletableFuture<>(); vm.load();
    assertEquals(2, repository.loads); assertTrue(vm.current().loading);
  }
  @Test public void checkboxChangesAreStringsAndDirty() {
    loaded(); vm.change("reservationsEnabled", "true");
    assertEquals("true", vm.current().fields.get("reservationsEnabled"));
    assertTrue(vm.current().dirty); assertTrue(vm.current().canSave);
  }
  @Test public void textChangeAndRevertingDetectsDirtyExactly() {
    loaded(); vm.change("businessWebsiteUrl", "https://example.test");
    assertTrue(vm.current().dirty); vm.change("businessWebsiteUrl", "");
    assertFalse(vm.current().dirty);
  }
  @Test public void saveAvailabilityRequiresDirtyValidData() {
    loaded(); vm.change("staffOrderEmail", "true"); assertFalse(vm.current().canSave);
    vm.change("staffOrderEmailAddress", "staff@example.test"); assertTrue(vm.current().canSave);
  }
  @Test public void successfulSaveUsesAuthoritativeResponseAndNextVersion() {
    loaded(); vm.change("businessWebsiteUrl", "https://example.test");
    vm.save(); assertTrue(vm.current().saving); assertEquals(4, repository.savedVersion);
    Map<String,String> normalized = new LinkedHashMap<>(repository.sent);
    normalized.put("businessWebsiteUrl", "https://example.test/");
    repository.write.complete(new BusinessSettingsApi.Snapshot(5, normalized));
    assertFalse(vm.current().dirty); assertEquals("https://example.test/", vm.current().fields.get("businessWebsiteUrl"));
    assertEquals("Business settings saved.", vm.current().message);
    vm.change("reservationsEnabled", "true"); repository.write = new CompletableFuture<>(); vm.save();
    assertEquals(5, repository.savedVersion);
  }
  @Test public void failedSavePreservesDraftAndBaseline() {
    loaded(); vm.change("businessWebsiteUrl", "https://example.test"); vm.save();
    repository.write.completeExceptionally(new IOException("Offline"));
    assertTrue(vm.current().dirty); assertTrue(vm.current().canSave);
    assertEquals("https://example.test", vm.current().fields.get("businessWebsiteUrl"));
    assertTrue(vm.current().message.contains("may mean the save completed"));
    vm.cancel(); assertEquals("", vm.current().fields.get("businessWebsiteUrl"));
  }
  @Test public void versionConflictPreservesEditsAndExplainsReload() {
    loaded(); vm.change("reservationsEnabled", "true"); vm.save();
    repository.write.completeExceptionally(new ApiFailure(409, "Conflict"));
    assertTrue(vm.current().dirty); assertTrue(vm.current().message.contains("Reload"));
  }
  @Test public void cancelNeverSubmits() {
    loaded(); vm.change("reservationsEnabled", "true"); vm.cancel();
    assertEquals(0, repository.saves); assertEquals(fields(), vm.current().fields); assertFalse(vm.current().dirty);
  }
  @Test public void emailValidationMatchesServerIncludingConditionalRequired() {
    loaded(); vm.change("staffOrderEmailAddress", "not-an-email"); assertFalse(vm.current().canSave);
    vm.change("staffOrderEmailAddress", ""); vm.change("staffOrderEmail", "true");
    assertTrue(vm.current().errors.containsKey("staffOrderEmailAddress"));
    vm.change("staffOrderEmailAddress", " staff@example.test "); assertTrue(vm.current().canSave);
  }
  @Test public void websiteRejectsCredentialsQueryTraversalAndCleartextRemote() {
    for (String value : Arrays.asList("http://example.test", "https://u:p@example.test", "https://example.test/?x=y",
        "https://example.test/#x", "https://example.test/a/../b", "https://example.test/a%20b", "https://example.test:0")) {
      Map<String,String> f = fields(); f.put("businessWebsiteUrl", value);
      assertTrue(value, BusinessSettingsViewModel.validate(f).containsKey("businessWebsiteUrl"));
    }
  }
  @Test public void validationRejectsControlsAndOverlongFields() {
    Map<String,String> f = fields(); f.put("businessWebsiteUrl", "https://example.test/\n");
    assertFalse(BusinessSettingsViewModel.validate(f).isEmpty());
    f.put("businessWebsiteUrl", String.join("", Collections.nCopies(501, "x")));
    assertFalse(BusinessSettingsViewModel.validate(f).isEmpty());
  }
  @Test public void smsRequiresVerificationAndOrderingNeedsPayment() {
    loaded(); vm.change("orderSms", "true"); assertFalse(vm.current().canSave);
    vm.change("orderPhoneRequired", "true"); assertTrue(vm.current().canSave);
    vm.change("orderingEnabled", "true"); vm.change("payAtRestaurantEnabled", "false");
    assertFalse(vm.current().canSave); vm.change("payidEnabled", "true"); assertTrue(vm.current().canSave);
  }
  @Test public void duplicateSavesAndEditingDuringSaveAreBlocked() {
    loaded(); vm.change("reservationsEnabled", "true"); vm.save(); vm.save(); vm.load();
    vm.change("reservationsEnabled", "false"); vm.cancel();
    assertEquals(1, repository.saves); assertEquals(1, repository.loads);
    assertEquals("true", vm.current().fields.get("reservationsEnabled"));
  }
  @Test public void unauthenticatedCannotLoadEditOrSave() {
    vm.onCleared(); repository.key = null;
    vm = new BusinessSettingsViewModel(repository, Runnable::run);
    vm.change("reservationsEnabled", "true"); vm.save();
    assertEquals(1, repository.loads); assertEquals(0, repository.saves); assertFalse(vm.current().authorized);
  }
  @Test public void expiryDuringLoadClearsAndRejectsLateResponse() {
    repository.revoke(); loaded();
    assertTrue(vm.current().fields.isEmpty()); assertFalse(vm.current().authorized);
  }
  @Test public void revocationDuringSaveCannotPublishSuccess() {
    loaded(); vm.change("reservationsEnabled", "true"); vm.save(); repository.revoke();
    repository.write.complete(new BusinessSettingsApi.Snapshot(5, repository.sent));
    assertTrue(vm.current().fields.isEmpty()); assertFalse(vm.current().message.contains("saved"));
  }
  @Test public void anotherSessionCannotReceiveOldDraft() {
    loaded(); repository.key = "another-admin-session"; repository.listener.run();
    assertFalse(vm.current().authorized); assertTrue(vm.current().fields.isEmpty());
  }
  @Test public void clearedViewModelRejectsStaleCompletion() {
    vm.onCleared(); loaded(); assertTrue(vm.current().fields.isEmpty());
  }
  @Test public void sectionStateIsIndependentFromFieldChangesAndCancel() {
    loaded(); vm.toggleSection(4); vm.change("reservationsEnabled", "true"); vm.cancel();
    assertFalse(vm.current().expanded.contains(4)); assertTrue(vm.current().expanded.contains(5));
  }
  @Test public void disablingVerificationRequiresExplicitConfirmation() {
    Map<String,String> f = fields(); f.put("orderPhoneRequired", "true");
    repository.read.complete(new BusinessSettingsApi.Snapshot(1, f));
    vm.change("orderPhoneRequired", "false"); assertTrue(vm.needsSaveConfirmation());
  }
}
