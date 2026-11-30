package dev.techlabs.staffplatform.features.paypal;

import com.google.gson.*;
import java.io.IOException;

/** Response contains presence flags only. No secret getter or credential placeholder exists. */
public final class PayPalSettingsApi {
  public static final String PATH = "api/staff/restaurant/configuration";
  public static final String CSRF = "api/staff/restaurant/csrf";
  public static final class Snapshot {
    public final long version;
    public final String environment, clientId, state, validation, returnUrl, environmentSource,
        clientIdSource, secretSource, updatedAt, updatedBy, testedAt;
    public final boolean configured, enabled, secretConfigured, encryptionAvailable, checkoutOffered;
    public Snapshot(long version, String environment, String clientId, String state, String validation,
        String returnUrl, String environmentSource, String clientIdSource, String secretSource,
        String updatedAt, String updatedBy, String testedAt, boolean configured, boolean enabled,
        boolean secretConfigured, boolean encryptionAvailable, boolean checkoutOffered) {
      this.version = version; this.environment = environment; this.clientId = clientId;
      this.state = state; this.validation = validation; this.returnUrl = returnUrl;
      this.environmentSource = environmentSource; this.clientIdSource = clientIdSource;
      this.secretSource = secretSource; this.updatedAt = updatedAt; this.updatedBy = updatedBy;
      this.testedAt = testedAt; this.configured = configured; this.enabled = enabled;
      this.secretConfigured = secretConfigured; this.encryptionAvailable = encryptionAvailable;
      this.checkoutOffered = checkoutOffered;
    }
    @Override public String toString() { return "PayPalConfiguration[redacted]"; }
  }
  private static String optional(JsonObject row, String name) {
    return row.has(name) && !row.get(name).isJsonNull() ? row.get(name).getAsString() : "";
  }
  public static Snapshot decode(JsonObject json) throws IOException {
    try {
      JsonObject row = json.getAsJsonObject("PAYPAL"), fields = row.getAsJsonObject("fields");
      JsonObject sources = row.getAsJsonObject("sources");
      long version = row.get("version").getAsLong();
      String environment = fields.get("environment").getAsString();
      if (version < 0 || !("sandbox".equals(environment) || "live".equals(environment))) throw new IllegalArgumentException();
      return new Snapshot(version, environment, fields.get("clientId").getAsString(),
          row.get("state").getAsString(), row.get("validationStatus").getAsString(),
          row.get("returnUrl").getAsString(), optional(sources,"environment"), optional(sources,"clientId"),
          optional(sources,"clientSecret"), optional(row,"updatedAt"), optional(row,"updatedBy"), optional(row,"testedAt"),
          row.get("configured").getAsBoolean(), row.get("enabled").getAsBoolean(),
          row.getAsJsonObject("secretsConfigured").get("clientSecret").getAsBoolean(),
          json.get("encryptionAvailable").getAsBoolean(),
          "true".equals(json.getAsJsonObject("SETTINGS").getAsJsonObject("fields").get("paypalEnabled").getAsString()));
    } catch (RuntimeException invalid) { throw new IOException("Incomplete PayPal configuration response."); }
  }
  public static JsonObject update(long version, String environment, String clientId, char[] replacement, boolean clear) {
    JsonObject body = new JsonObject(), fields = new JsonObject(), secrets = new JsonObject();
    fields.addProperty("environment",environment); fields.addProperty("clientId",clientId);
    body.addProperty("version",version); body.add("fields",fields);
    if (replacement.length > 0) secrets.addProperty("clientSecret",new String(replacement));
    body.add("secrets",secrets);
    JsonArray clears = new JsonArray(); if (clear) clears.add("clientSecret"); body.add("clearSecrets",clears);
    return body;
  }
  public static final class Diagnostic {
    public final Snapshot configuration;
    public final String status;
    public Diagnostic(Snapshot configuration, String status) { this.configuration = configuration; this.status = status; }
  }
  public static Diagnostic diagnostic(JsonObject response) throws IOException {
    try {
      String status = response.get("status").getAsString();
      if (!status.equals("VALID") && !status.equals("INVALID")) throw new IllegalArgumentException();
      return new Diagnostic(decode(response.getAsJsonObject("configuration")), status);
    } catch (RuntimeException invalid) { throw new IOException("Incomplete diagnostic response."); }
  }
  private PayPalSettingsApi() {}
}
