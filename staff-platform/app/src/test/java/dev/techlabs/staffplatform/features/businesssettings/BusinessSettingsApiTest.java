package dev.techlabs.staffplatform.features.businesssettings;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class BusinessSettingsApiTest {
  private JsonObject response() {
    JsonObject row = new JsonObject(), fields = new JsonObject(), response = new JsonObject();
    BusinessSettingsViewModelTest.fields().forEach(fields::addProperty);
    row.addProperty("version", 7); row.add("fields", fields);
    response.add("SETTINGS", row);
    JsonObject secrets = new JsonObject(); secrets.addProperty("clientSecret", "never-map-this");
    response.add("PAYPAL", secrets); return response;
  }
  @Test public void mapsAllAndOnlyBusinessFields() throws Exception {
    BusinessSettingsApi.Snapshot s = BusinessSettingsApi.decode(response());
    assertEquals(16, s.fields.size()); assertEquals(7, s.version);
    assertFalse(s.fields.containsKey("clientSecret"));
  }
  @Test public void versionedPayloadContainsOnlySettingsNoSecrets() throws Exception {
    BusinessSettingsApi.Snapshot s = BusinessSettingsApi.decode(response());
    Map<String,String> fields = new LinkedHashMap<>(s.fields); fields.put("clientSecret", "never-send");
    JsonObject body = BusinessSettingsApi.update(s, fields);
    assertEquals(2, body.size()); assertEquals(16, body.getAsJsonObject("fields").size());
    assertFalse(body.toString().contains("never-send")); assertEquals(7, body.get("version").getAsLong());
  }
  @Test(expected=IOException.class) public void missingFieldFailsClosed() throws Exception {
    JsonObject r = response(); r.getAsJsonObject("SETTINGS").getAsJsonObject("fields").remove("orderingEnabled");
    BusinessSettingsApi.decode(r);
  }
  @Test(expected=IOException.class) public void invalidBooleanFailsClosed() throws Exception {
    JsonObject r = response(); r.getAsJsonObject("SETTINGS").getAsJsonObject("fields").addProperty("orderingEnabled", "yes");
    BusinessSettingsApi.decode(r);
  }
}
