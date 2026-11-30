package dev.techlabs.staffplatform.features.paypal;

import androidx.arch.core.executor.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import static org.junit.Assert.*;

public class PayPalSettingsViewModelTest {
  static final class Fake implements PayPalSettingsRepository{
    String key="admin-session";Runnable changed;int reads,writes,tests;boolean clear;int replacementLength;
    String savedEnvironment,savedId;long version;
    CompletableFuture<PayPalSettingsApi.Snapshot> read=new CompletableFuture<>(),write=new CompletableFuture<>();
    CompletableFuture<PayPalSettingsApi.Diagnostic> diagnostic=new CompletableFuture<>();
    public String sessionKey(){return key;}
    public AutoCloseable observeSession(Runnable r){changed=r;return ()->changed=null;}
    public CompletableFuture<PayPalSettingsApi.Snapshot> load(String key){reads++;return read;}
    public CompletableFuture<PayPalSettingsApi.Snapshot> save(String key,long v,String env,String id,char[] secret,boolean clear){
      writes++;version=v;savedEnvironment=env;savedId=id;replacementLength=secret.length;this.clear=clear;return write;
    }
    public CompletableFuture<PayPalSettingsApi.Diagnostic> test(String key,long v){tests++;version=v;return diagnostic;}
    void revoke(){key=null;changed.run();}
  }
  private Fake repo;private PayPalSettingsViewModel vm;
  @Before public void setup(){
    ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor(){
      public void executeOnDiskIO(Runnable r){r.run();}public void postToMainThread(Runnable r){r.run();}
      public boolean isMainThread(){return true;}
    });repo=new Fake();vm=new PayPalSettingsViewModel(repo,Runnable::run);
  }
  @After public void cleanup(){vm.onCleared();ArchTaskExecutor.getInstance().setDelegate(null);}
  private void load(){repo.read.complete(PayPalFixtures.snapshot());}
  private char[] replacement(){return "fixture-replacement-only".toCharArray();}
  @Test public void loadingPreventsEditing(){assertTrue(vm.current().busy);vm.editClientId("ignored");assertEquals("",vm.current().clientId);}
  @Test public void retrievalPopulatesEnvironmentAndFlags(){load();assertEquals("sandbox",vm.current().environment);assertTrue(vm.current().configuration.secretConfigured);assertFalse(vm.current().dirty);assertTrue(vm.current().canTest);}
  @Test public void retrievalFailureNeverExposesExceptionDetails(){
    repo.read.completeExceptionally(new IOException("sensitive-provider-detail"));
    assertFalse(vm.current().busy);assertNull(vm.current().configuration);assertFalse(vm.current().message.contains("sensitive-provider-detail"));
  }
  @Test public void unauthenticatedCannotLoadOrSave(){
    vm.onCleared();repo.key=null;vm=new PayPalSettingsViewModel(repo,Runnable::run);
    char[] secret=replacement();vm.save(secret);assertEquals(1,repo.reads);assertEquals(0,repo.writes);assertFalse(vm.current().authorized);
    for(char c:secret)assertEquals(0,c);
  }
  @Test public void environmentAndClientIdChangesAreDirty(){load();vm.editEnvironment("live");assertTrue(vm.current().canSave);assertFalse(vm.current().canTest);vm.editEnvironment("sandbox");assertFalse(vm.current().dirty);}
  @Test public void unchangedSecretIsNotIncludedInSave(){
    load();vm.editClientId("changed-public-id");vm.save(new char[0]);
    assertEquals(0,repo.replacementLength);assertFalse(repo.clear);assertEquals(4,repo.version);
  }
  @Test public void replacementSetsOnlyPresenceAndWipesCallerBuffer(){
    load();vm.replaceSecret();vm.secretEdited(true,true);char[] secret=replacement();vm.save(secret);
    assertEquals(1,repo.writes);assertEquals(24,repo.replacementLength);for(char c:secret)assertEquals(0,c);
    assertFalse(vm.current().secretPresent);assertFalse(vm.current().toString().contains("fixture"));
  }
  @Test public void clearingAndReplacementAreMutuallyExclusive(){
    load();vm.replaceSecret();vm.secretEdited(true,true);vm.clearExisting(true);
    assertFalse(vm.current().secretPresent);assertTrue(vm.current().clearing);vm.save(new char[0]);assertTrue(repo.clear);
  }
  @Test public void maskedPlaceholderCannotBeSaved(){
    load();vm.secretEdited(true,false);assertFalse(vm.current().canSave);char[] secret="********".toCharArray();vm.save(secret);assertEquals(0,repo.writes);
  }
  @Test public void invalidEnvironmentAndControlCharactersBlockSave(){
    load();vm.editEnvironment("unknown");assertFalse(vm.current().canSave);
    vm.editEnvironment("sandbox");vm.editClientId("bad\nvalue");assertFalse(vm.current().canSave);
  }
  @Test public void longClientIdAndSecretAreRejected(){
    load();vm.editClientId(String.join("",Collections.nCopies(501,"x")));assertFalse(vm.current().canSave);
    vm.cancel();vm.secretEdited(true,false);assertFalse(vm.current().canSave);
  }
  @Test public void backendEncryptionAbsenceDisablesReplacement(){
    com.google.gson.JsonObject json=PayPalFixtures.response();json.addProperty("encryptionAvailable",false);
    try{repo.read.complete(PayPalSettingsApi.decode(json));}catch(Exception e){throw new AssertionError(e);}
    vm.replaceSecret();assertFalse(vm.current().replacing);vm.secretEdited(true,true);assertFalse(vm.current().canSave);
  }
  @Test public void cancelRestoresBaselineWithoutIo(){
    load();vm.editClientId("draft");vm.secretEdited(true,true);vm.cancel();
    assertEquals(PayPalFixtures.snapshot().clientId,vm.current().clientId);assertFalse(vm.current().dirty);assertEquals(0,repo.writes);
  }
  @Test public void successfulSaveUsesAuthoritativeResponse(){
    load();vm.editClientId("draft");vm.save(new char[0]);repo.write.complete(PayPalFixtures.snapshot());
    assertFalse(vm.current().dirty);assertFalse(vm.current().busy);assertTrue(vm.current().message.contains("saved"));
  }
  @Test public void failedSaveRetainsNonSecretEditsButClearsReplacement(){
    load();vm.editClientId("draft");vm.replaceSecret();vm.secretEdited(true,true);vm.save(replacement());
    repo.write.completeExceptionally(new IOException("provider-secret-echo"));
    assertEquals("draft",vm.current().clientId);assertFalse(vm.current().secretPresent);
    assertFalse(vm.current().message.contains("provider-secret-echo"));assertTrue(vm.current().message.contains("Reload to confirm"));
  }
  @Test public void duplicateSubmissionsAndEditsAreBlockedWhileSaving(){
    load();vm.editClientId("draft");vm.save(new char[0]);vm.save(new char[0]);vm.editClientId("ignored");vm.load();
    assertEquals(1,repo.writes);assertEquals("draft",vm.current().clientId);assertEquals(1,repo.reads);
  }
  @Test public void secretLossDuringRotationIsExplicitAndNoValueIsRetained(){
    load();vm.editClientId("draft");vm.replaceSecret();vm.secretEdited(true,true);int revision=vm.current().secretRevision;
    vm.clearTransientSecret();assertTrue(vm.current().secretRevision>revision);assertFalse(vm.current().secretPresent);
    assertEquals("draft",vm.current().clientId);assertTrue(vm.current().message.contains("Re-enter"));
  }
  @Test public void expiryDuringLoadRejectsLateResponse(){repo.revoke();load();assertNull(vm.current().configuration);assertFalse(vm.current().authorized);}
  @Test public void revocationDuringSaveCannotPublishSuccess(){
    load();vm.editClientId("draft");vm.save(new char[0]);repo.revoke();repo.write.complete(PayPalFixtures.snapshot());
    assertNull(vm.current().configuration);assertFalse(vm.current().message.contains("saved"));
  }
  @Test public void changedSessionErasesDraft(){load();vm.editClientId("draft");repo.key="new-admin";repo.changed.run();assertEquals("",vm.current().clientId);assertFalse(vm.current().authorized);}
  @Test public void closedViewModelRejectsLateResponse(){vm.onCleared();load();assertNull(vm.current().configuration);}
  @Test public void diagnosticsUsesSavedVersionAndRequiresCleanConfiguredState(){
    load();vm.editClientId("draft");vm.test();assertEquals(0,repo.tests);vm.cancel();vm.test();vm.test();
    assertEquals(1,repo.tests);assertEquals(4,repo.version);
    repo.diagnostic.complete(new PayPalSettingsApi.Diagnostic(PayPalFixtures.snapshot(),"INVALID"));
    assertTrue(vm.current().message.contains("failed"));assertFalse(vm.current().dirty);
  }
  @Test public void diagnosticErrorDoesNotExposeProviderText(){
    load();vm.test();repo.diagnostic.completeExceptionally(new IOException("private-echo"));
    assertFalse(vm.current().message.contains("private-echo"));assertFalse(vm.current().busy);
  }
  @Test public void conflictPreservesDraftAndRequiresReview(){
    load();vm.editClientId("draft");vm.save(new char[0]);repo.write.completeExceptionally(new ApiFailure(409,"conflict"));
    assertTrue(vm.current().message.contains("Reload"));assertEquals("draft",vm.current().clientId);
  }
  @Test public void expansionIndependentOfDraftAndCancel(){load();vm.toggleSection(2);vm.editEnvironment("live");vm.cancel();assertFalse(vm.current().expanded.contains(2));}
}
