package dev.techlabs.staffplatform.features.smtpsettings;
import com.google.gson.*;
import java.io.IOException;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class SmtpSettingsApiTest{
  @Test public void exactMappingExcludesAnyPasswordValue()throws Exception{
    JsonObject json=SmtpFixtures.response();json.getAsJsonObject("SMTP").getAsJsonObject("fields").addProperty("password","fixture-never-map");
    SmtpSettingsApi.Snapshot snapshot=SmtpSettingsApi.decode(json);
    assertEquals(5,snapshot.fields.size());assertFalse(snapshot.fields.containsKey("password"));assertTrue(snapshot.passwordConfigured);
    assertFalse(snapshot.toString().contains("fixture-never-map"));
  }
  @Test public void blankPasswordPreservesWithNoSecretEntry(){
    JsonObject body=SmtpSettingsApi.update(7,SmtpFixtures.fields(),new char[0],false);
    assertEquals(0,body.getAsJsonObject("secrets").size());assertEquals(0,body.getAsJsonArray("clearSecrets").size());
  }
  @Test public void whitespacePasswordIsAlsoOmitted(){
    assertEquals(0,SmtpSettingsApi.update(7,SmtpFixtures.fields(),"   ".toCharArray(),false).getAsJsonObject("secrets").size());
  }
  @Test public void replacementOnlyUsesWriteOnlySecrets(){
    JsonObject body=SmtpSettingsApi.update(7,SmtpFixtures.fields(),"fixture-only".toCharArray(),false);
    assertTrue(body.getAsJsonObject("secrets").has("password"));assertFalse(body.getAsJsonObject("fields").has("password"));assertEquals(7,body.get("version").getAsLong());
  }
  @Test public void explicitClearHasNoReplacement(){
    JsonObject body=SmtpSettingsApi.update(7,SmtpFixtures.fields(),new char[0],true);
    assertEquals("password",body.getAsJsonArray("clearSecrets").get(0).getAsString());assertEquals(0,body.getAsJsonObject("secrets").size());
  }
  @Test(expected=IllegalArgumentException.class)public void replacementAndClearAreRejected(){
    SmtpSettingsApi.update(7,SmtpFixtures.fields(),"fixture-only".toCharArray(),true);
  }
  @Test(expected=IllegalArgumentException.class)public void maskedPlaceholderIsRejected(){SmtpSettingsApi.update(7,SmtpFixtures.fields(),"*****".toCharArray(),false);}
  @Test(expected=IOException.class)public void incompleteResponseFailsClosed()throws Exception{SmtpSettingsApi.decode(new JsonObject());}
  @Test public void diagnosticMapsAuthoritativeConfiguration()throws Exception{
    JsonObject json=new JsonObject();json.addProperty("status","VALID");json.add("configuration",SmtpFixtures.response());
    assertEquals(7,SmtpSettingsApi.diagnostic(json).configuration.version);
  }
}
