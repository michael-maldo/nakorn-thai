package dev.techlabs.staffplatform.features.paypal;

import com.google.gson.*;
import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.*;

public class PayPalSettingsApiTest {
  @Test public void responseMapsStatusAndPresenceButNeverSecret() throws Exception {
    JsonObject json=PayPalFixtures.response();
    json.getAsJsonObject("PAYPAL").getAsJsonObject("fields").addProperty("clientSecret","must-not-map");
    PayPalSettingsApi.Snapshot value=PayPalSettingsApi.decode(json);
    assertTrue(value.secretConfigured);assertEquals("sandbox",value.environment);
    assertEquals("NOT_TESTED",value.validation);assertFalse(value.toString().contains("must-not-map"));
    for(java.lang.reflect.Field field:value.getClass().getFields())assertNotEquals("clientSecret",field.getName());
  }
  @Test public void unchangedSecretProducesEmptySecretsNotPlaceholder(){
    JsonObject body=PayPalSettingsApi.update(4,"sandbox","fixture-public-id",new char[0],false);
    assertEquals(0,body.getAsJsonObject("secrets").size());assertEquals(0,body.getAsJsonArray("clearSecrets").size());
    assertEquals(4,body.get("version").getAsLong());assertFalse(body.getAsJsonObject("fields").has("clientSecret"));
  }
  @Test public void explicitReplacementIsWriteOnly(){
    JsonObject body=PayPalSettingsApi.update(4,"sandbox","fixture-public-id","fixture-only".toCharArray(),false);
    assertTrue(body.getAsJsonObject("secrets").has("clientSecret"));assertEquals(2,body.getAsJsonObject("fields").size());
  }
  @Test public void clearUsesExplicitClearListNotEmptyReplacement(){
    JsonObject body=PayPalSettingsApi.update(4,"sandbox","fixture-public-id",new char[0],true);
    assertEquals("clientSecret",body.getAsJsonArray("clearSecrets").get(0).getAsString());
    assertEquals(0,body.getAsJsonObject("secrets").size());
  }
  @Test public void diagnosticReadsReturnedConfiguration() throws Exception {
    JsonObject json=new JsonObject();json.addProperty("status","VALID");json.add("configuration",PayPalFixtures.response());
    assertEquals(4,PayPalSettingsApi.diagnostic(json).configuration.version);
  }
  @Test(expected=IOException.class) public void incompleteResponseFailsClosed() throws Exception {PayPalSettingsApi.decode(new JsonObject());}
}
