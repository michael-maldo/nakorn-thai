package dev.techlabs.staffplatform.features.smtpsettings;

import androidx.arch.core.executor.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import static org.junit.Assert.*;

public class SmtpSettingsViewModelTest{
  static final class Fake implements SmtpSettingsRepository{
    String key="verified-admin";Runnable listener;int reads,writes,diagnostics,passwordLength;boolean clear;
    long submittedVersion;Map<String,String> submittedFields;String submittedRecipient;
    CompletableFuture<SmtpSettingsApi.Snapshot> read=new CompletableFuture<>(),write=new CompletableFuture<>();
    CompletableFuture<SmtpSettingsApi.Diagnostic> diagnostic=new CompletableFuture<>();
    public String sessionKey(){return key;}
    public AutoCloseable observeSession(Runnable r){listener=r;return ()->listener=null;}
    public CompletableFuture<SmtpSettingsApi.Snapshot> load(String key){reads++;return read;}
    public CompletableFuture<SmtpSettingsApi.Snapshot> save(String key,long version,Map<String,String> fields,char[] password,boolean clear){
      writes++;submittedVersion=version;submittedFields=fields;passwordLength=password.length;this.clear=clear;return write;
    }
    public CompletableFuture<SmtpSettingsApi.Diagnostic> diagnose(String key,long version,String recipient){
      diagnostics++;submittedVersion=version;submittedRecipient=recipient;return diagnostic;
    }
    void revoke(){key=null;listener.run();}
  }
  private Fake repo;private SmtpSettingsViewModel vm;
  @Before public void setup(){
    ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor(){
      public void executeOnDiskIO(Runnable r){r.run();}public void postToMainThread(Runnable r){r.run();}public boolean isMainThread(){return true;}
    });repo=new Fake();vm=new SmtpSettingsViewModel(repo,Runnable::run);
  }
  @After public void cleanup(){vm.onCleared();ArchTaskExecutor.getInstance().setDelegate(null);}
  private void loaded(){repo.read.complete(SmtpFixtures.snapshot());}
  private char[] replacement(){return "fixture-replacement-only".toCharArray();}
  @Test public void initialLoadDisablesEditing(){assertTrue(vm.current().busy);vm.change("host","ignored");assertTrue(vm.current().fields.isEmpty());assertFalse(vm.current().canSave);}
  @Test public void loadMapsEveryFieldAndReadiness(){loaded();assertEquals(SmtpFixtures.fields(),vm.current().fields);assertTrue(vm.current().configuration.passwordConfigured);assertTrue(vm.current().canTest);assertFalse(vm.current().dirty);}
  @Test public void loadFailureUsesSafeMessageAndCanReload(){
    repo.read.completeExceptionally(new IOException("sensitive-server-echo"));assertFalse(vm.current().busy);assertNull(vm.current().configuration);
    assertFalse(vm.current().message.contains("sensitive-server-echo"));repo.read=new CompletableFuture<>();vm.load();assertEquals(2,repo.reads);
  }
  @Test public void starttlsChangesAreDirtyAndStringBased(){loaded();vm.change("starttls","false");assertTrue(vm.current().canSave);assertEquals("false",vm.current().fields.get("starttls"));vm.change("starttls","true");assertFalse(vm.current().dirty);}
  @Test public void validPortsMatchBackendIntegerBounds(){
    loaded();for(String port:Arrays.asList("1","25","587","65535")){vm.change("port",port);assertFalse(port,vm.current().errors.containsKey("port"));}
  }
  @Test public void invalidPortsBlockSave(){
    loaded();for(String port:Arrays.asList("","0","65536","25.5"," 25","-1","abc","2147483648")){vm.change("port",port);assertTrue(port,vm.current().errors.containsKey("port"));assertFalse(vm.current().canSave);}
  }
  @Test public void hostValidationUsesServerReadinessSyntax(){
    loaded();for(String host:Arrays.asList("https://smtp.example.test","smtp host","smtp.example.test/path")){vm.change("host",host);assertTrue(vm.current().errors.containsKey("host"));}
    vm.change("host","127.0.0.1");assertFalse(vm.current().errors.containsKey("host"));
  }
  @Test public void blankHostAndSenderMayBeSavedAsIncompleteConfiguration(){
    loaded();vm.change("host","");vm.change("from","");assertTrue(vm.current().canSave);
  }
  @Test public void senderValidationAndControlCharactersAreRejected(){
    loaded();vm.change("from","invalid");assertTrue(vm.current().errors.containsKey("from"));
    vm.change("from","sender@example.test");vm.change("username","bad\nvalue");assertTrue(vm.current().errors.containsKey("username"));
  }
  @Test public void overlongFieldsAreRejected(){loaded();vm.change("username",String.join("",Collections.nCopies(501,"x")));assertFalse(vm.current().canSave);}
  @Test public void unchangedPasswordIsOmitted(){loaded();vm.change("host","other.example.test");vm.save(new char[0]);assertEquals(0,repo.passwordLength);assertFalse(repo.clear);assertEquals(7,repo.submittedVersion);}
  @Test public void replacementOnlyUsesTransientBuffer(){
    loaded();vm.replacePassword();vm.passwordEdited(true,true);char[] input=replacement();vm.save(input);
    assertTrue(repo.passwordLength>0);for(char c:input)assertEquals(0,c);assertFalse(vm.current().passwordPresent);assertFalse(vm.current().toString().contains("fixture"));
  }
  @Test public void replacementAndClearingAreExclusive(){
    loaded();vm.replacePassword();vm.passwordEdited(true,true);vm.clearExisting(true);
    assertFalse(vm.current().passwordPresent);assertFalse(vm.current().replacing);vm.save(new char[0]);assertTrue(repo.clear);
  }
  @Test public void maskedAndOverlongPasswordsBlockSave(){
    loaded();vm.passwordEdited(true,false);assertFalse(vm.current().canSave);char[] input="********".toCharArray();vm.save(input);assertEquals(0,repo.writes);
  }
  @Test public void missingEncryptionKeyBlocksReplacement()throws Exception{
    com.google.gson.JsonObject response=SmtpFixtures.response();response.addProperty("encryptionAvailable",false);
    repo.read.complete(SmtpSettingsApi.decode(response));vm.replacePassword();assertFalse(vm.current().replacing);
    vm.passwordEdited(true,true);assertFalse(vm.current().canSave);
  }
  @Test public void cancelRestoresBaselineWithoutIo(){
    loaded();vm.change("host","draft.example.test");vm.passwordEdited(true,true);vm.cancel();
    assertEquals(SmtpFixtures.fields(),vm.current().fields);assertFalse(vm.current().dirty);assertEquals(0,repo.writes);
  }
  @Test public void reloadReplacesAuthoritativeBaseline(){
    loaded();repo.read=new CompletableFuture<>();vm.load();Map<String,String> fields=SmtpFixtures.fields();fields.put("host","fresh.example.test");
    SmtpSettingsApi.Snapshot old=SmtpFixtures.snapshot();repo.read.complete(new SmtpSettingsApi.Snapshot(8,fields,old.sources,true,false,true,true,old.state,old.validation,"","",""));
    assertEquals("fresh.example.test",vm.current().fields.get("host"));assertFalse(vm.current().dirty);
  }
  @Test public void successfulSaveUsesReturnedVersionAndNormalizations(){
    loaded();vm.change("host","other.example.test");vm.save(new char[0]);repo.write.complete(SmtpFixtures.snapshot());
    assertEquals(SmtpFixtures.fields(),vm.current().fields);assertFalse(vm.current().dirty);assertTrue(vm.current().message.contains("saved"));
  }
  @Test public void failedSaveKeepsNonSecretEditsAndExplainsUncertainty(){
    loaded();vm.change("host","draft.example.test");vm.passwordEdited(true,true);vm.save(replacement());
    repo.write.completeExceptionally(new IOException("password-echo"));assertEquals("draft.example.test",vm.current().fields.get("host"));
    assertFalse(vm.current().passwordPresent);assertTrue(vm.current().message.contains("may have completed"));assertFalse(vm.current().message.contains("password-echo"));
  }
  @Test public void conflictRetainsDraftAndRequestsReload(){
    loaded();vm.change("host","draft.example.test");vm.save(new char[0]);repo.write.completeExceptionally(new ApiFailure(409,"conflict"));
    assertTrue(vm.current().dirty);assertTrue(vm.current().message.contains("Reload"));
  }
  @Test public void duplicateSaveAndEditsAreBlocked(){
    loaded();vm.change("host","draft.example.test");vm.save(new char[0]);vm.save(new char[0]);vm.change("host","ignored");vm.load();
    assertEquals(1,repo.writes);assertEquals(1,repo.reads);assertEquals("draft.example.test",vm.current().fields.get("host"));
  }
  @Test public void rotationClearsPasswordPresenceRetainsPublicDraft(){
    loaded();vm.change("host","draft.example.test");vm.replacePassword();vm.passwordEdited(true,true);int revision=vm.current().passwordRevision;
    vm.clearTransientPassword();assertFalse(vm.current().passwordPresent);assertTrue(vm.current().passwordRevision>revision);
    assertEquals("draft.example.test",vm.current().fields.get("host"));assertTrue(vm.current().message.contains("Re-enter"));
  }
  @Test public void sectionExpansionSurvivesCancel(){loaded();vm.toggleSection(1);vm.change("starttls","false");vm.cancel();assertFalse(vm.current().expanded.contains(1));}
  @Test public void unauthenticatedOperationsAreDenied(){
    vm.onCleared();repo.key=null;vm=new SmtpSettingsViewModel(repo,Runnable::run);vm.change("host","denied");vm.save(replacement());vm.testConnection();vm.sendTestEmail("test@example.test");
    assertEquals(1,repo.reads);assertEquals(0,repo.writes);assertEquals(0,repo.diagnostics);assertFalse(vm.current().authorized);
  }
  @Test public void expiryDuringLoadRejectsLateResponse(){repo.revoke();loaded();assertNull(vm.current().configuration);assertTrue(vm.current().fields.isEmpty());}
  @Test public void revocationDuringSaveCannotPublishSuccess(){
    loaded();vm.change("host","draft.example.test");vm.save(new char[0]);repo.revoke();repo.write.complete(SmtpFixtures.snapshot());
    assertNull(vm.current().configuration);assertFalse(vm.current().message.contains("saved"));
  }
  @Test public void newSessionCannotReceiveOldDraft(){loaded();repo.key="another-admin";repo.listener.run();assertTrue(vm.current().fields.isEmpty());assertFalse(vm.current().authorized);}
  @Test public void clearedViewModelRejectsLateLoad(){vm.onCleared();loaded();assertNull(vm.current().configuration);}
  @Test public void validRecipientDoesNotMakeConfigurationDirty(){
    loaded();vm.recipient("test@example.test");assertTrue(vm.current().canSendEmail);assertFalse(vm.current().dirty);assertFalse(vm.current().canSave);
  }
  @Test public void invalidRecipientsBlockEmail(){
    loaded();for(String email:Arrays.asList("","bad","a@","@example.test","a b@example.test","a@example..test","a@.example.test","a@example.test\nBcc:x@example.test")){
      vm.recipient(email);assertFalse(email,vm.current().canSendEmail);
    }
    assertFalse(SmtpSettingsViewModel.validateRecipient("test@localhost").length()>0);
    assertFalse(SmtpSettingsViewModel.validateRecipient(String.join("",Collections.nCopies(255,"a"))+"@example.test").isEmpty());
  }
  @Test public void dirtyConfigurationDisablesBothDiagnostics(){
    loaded();vm.recipient("test@example.test");vm.change("starttls","false");vm.testConnection();vm.sendTestEmail("test@example.test");
    assertEquals(0,repo.diagnostics);assertFalse(vm.current().canTest);assertFalse(vm.current().canSendEmail);
  }
  @Test public void connectionDiagnosticUsesSavedVersionAndNoRecipient(){
    loaded();vm.testConnection();vm.testConnection();vm.sendTestEmail("test@example.test");
    assertEquals(1,repo.diagnostics);assertEquals(7,repo.submittedVersion);assertNull(repo.submittedRecipient);
    repo.diagnostic.complete(new SmtpSettingsApi.Diagnostic(SmtpFixtures.snapshot(),"VALID"));assertTrue(vm.current().message.contains("No email was sent"));
  }
  @Test public void sendTestEmailRequiresMatchingConfirmedRecipient(){
    loaded();vm.recipient("first@example.test");vm.sendTestEmail("other@example.test");assertEquals(0,repo.diagnostics);
    vm.sendTestEmail("first@example.test");assertEquals("first@example.test",repo.submittedRecipient);
    vm.sendTestEmail("first@example.test");assertEquals(1,repo.diagnostics);
    repo.diagnostic.complete(new SmtpSettingsApi.Diagnostic(SmtpFixtures.snapshot(),"VALID"));
    assertTrue(vm.current().message.contains("Inbox delivery is not confirmed"));
  }
  @Test public void invalidDiagnosticDoesNotReportSuccess(){
    loaded();vm.testConnection();repo.diagnostic.complete(new SmtpSettingsApi.Diagnostic(SmtpFixtures.snapshot(),"INVALID"));
    assertTrue(vm.current().message.contains("failed"));assertFalse(vm.current().busy);
  }
  @Test public void uncertainEmailOutcomeNeverRetriesOrExposesBackendText(){
    loaded();vm.recipient("test@example.test");vm.sendTestEmail("test@example.test");
    repo.diagnostic.completeExceptionally(new IOException("sensitive-echo"));
    assertTrue(vm.current().message.contains("Delivery outcome is unknown"));assertEquals(1,repo.diagnostics);
    assertFalse(vm.current().message.contains("sensitive-echo"));
  }
  @Test public void revokedDiagnosticCannotPublishResponse(){
    loaded();vm.testConnection();repo.revoke();repo.diagnostic.complete(new SmtpSettingsApi.Diagnostic(SmtpFixtures.snapshot(),"VALID"));
    assertNull(vm.current().configuration);assertFalse(vm.current().message.contains("succeeded"));
  }
}
