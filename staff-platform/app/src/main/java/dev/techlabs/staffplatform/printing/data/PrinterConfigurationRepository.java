package dev.techlabs.staffplatform.printing.data;

import android.content.Context;
import android.content.SharedPreferences;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import com.google.gson.*;
import java.util.*;
import dev.techlabs.staffplatform.printing.auth.*;
import static dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.Operation.CONFIGURE;

public final class PrinterConfigurationRepository {
  public interface Store {
    String read();

    boolean write(String json);
  }

  private final Store store;
  private final PrinterAuthorization authorization;
  public String warning = "";

  public PrinterConfigurationRepository(Context c) {
    this(c, PrinterAuthorization.DENY_ALL);
  }

  public PrinterConfigurationRepository(Context c, PrinterAuthorization authorization) {
    this.authorization = Objects.requireNonNull(authorization);
    SharedPreferences p = c.getSharedPreferences("printer_profiles_v1", Context.MODE_PRIVATE);
    store =
        new Store() {
          public String read() {
            return p.getString("profiles", "{\"schemaVersion\":1,\"profiles\":[]}");
          }

          public boolean write(String s) {
            return p.edit().putString("profiles", s).commit();
          }
        };
  }

  public PrinterConfigurationRepository(Store s) {
    this(s, PrinterAuthorization.DENY_ALL);
  }

  public PrinterConfigurationRepository(Store s, PrinterAuthorization authorization) {
    store = s;
    this.authorization = Objects.requireNonNull(authorization);
  }

  public synchronized List<PrinterProfile> load() {
    return load(new JsonArray());
  }

  private List<PrinterProfile> load(JsonArray skipped) {
    warning = "";
    List<PrinterProfile> result = new ArrayList<>();
    try {
      JsonObject o = JsonParser.parseString(store.read()).getAsJsonObject();
      if (o.get("schemaVersion").getAsInt() != 1) throw new Exception();
      Set<String> ids = new HashSet<>();
      for (JsonElement e : o.getAsJsonArray("profiles")) {
        try {
          for (String field :
              new String[] {
                "id",
                "schemaVersion",
                "name",
                "type",
                "endpoint",
                "driver",
                "assignment",
                "timezone"
              })
            if (!e.getAsJsonObject().has(field) || e.getAsJsonObject().get(field).isJsonNull())
              throw new IllegalArgumentException("Missing profile field");
          PrinterProfile p = new Gson().fromJson(e, PrinterProfile.class);
          if (p.docketFormat == null || p.docketFormat.trim().isEmpty()) p.docketFormat = "KITCHEN";
          p.validate();
          if (!ids.add(p.id)) throw new Exception();
          result.add(p);
        } catch (Exception bad) {
          skipped.add(e);
          warning = "Unsupported or invalid printer profiles were retained but are unavailable.";
        }
      }
    } catch (Exception bad) {
      warning =
          "Printer configuration is malformed or uses an unsupported schema. Existing data"
              + " retained; saving is blocked.";
    }
    return result;
  }

  public synchronized void save(List<PrinterProfile> profiles) {
    save(profiles, PrinterAccess.acquire(authorization, CONFIGURE));
  }

  public synchronized void save(List<PrinterProfile> profiles, PrinterAccess.Lease owner) {
    PrinterAccess.Lease access = PrinterAccess.acquire(authorization, CONFIGURE);
    owner.require(CONFIGURE);
    JsonArray skipped = new JsonArray();
    load(skipped);
    if (warning.contains("saving is blocked")) throw new IllegalStateException(warning);
    Set<String> ids = new HashSet<>();
    for (PrinterProfile p : profiles) {
      p.validate();
      if (!ids.add(p.id)) throw new IllegalArgumentException("Duplicate profile identifier");
    }
    JsonObject o = new JsonObject();
    o.addProperty("schemaVersion", 1);
    JsonArray stored = new Gson().toJsonTree(profiles).getAsJsonArray();
    stored.addAll(skipped);
    o.add("profiles", stored);
    String json = o.toString();
    owner.require(CONFIGURE);
    access.check();
    if (!store.write(json))
      throw new IllegalStateException("Could not save printer settings");
  }
}
