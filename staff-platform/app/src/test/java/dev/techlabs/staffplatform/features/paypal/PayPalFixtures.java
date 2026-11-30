package dev.techlabs.staffplatform.features.paypal;

import com.google.gson.*;
public final class PayPalFixtures {
  public static JsonObject response(){
    JsonObject json=new JsonObject(), row=new JsonObject(), fields=new JsonObject(), sources=new JsonObject(), flags=new JsonObject();
    fields.addProperty("environment","sandbox");fields.addProperty("clientId","fixture-public-client-id");
    sources.addProperty("environment","DASHBOARD");sources.addProperty("clientId","ENVIRONMENT_DEFAULT");sources.addProperty("clientSecret","DASHBOARD");
    flags.addProperty("clientSecret",true);
    row.addProperty("version",4);row.add("fields",fields);row.add("sources",sources);row.add("secretsConfigured",flags);
    row.addProperty("configured",true);row.addProperty("enabled",false);row.addProperty("state","CONFIGURED");
    row.addProperty("validationStatus","NOT_TESTED");row.addProperty("returnUrl","https://example.test/#/order-confirmation");
    json.add("PAYPAL",row);json.addProperty("encryptionAvailable",true);
    JsonObject settings=new JsonObject(), values=new JsonObject();values.addProperty("paypalEnabled","false");
    settings.add("fields",values);json.add("SETTINGS",settings);return json;
  }
  public static PayPalSettingsApi.Snapshot snapshot(){
    try{return PayPalSettingsApi.decode(response());}catch(Exception impossible){throw new AssertionError(impossible);}
  }
}
