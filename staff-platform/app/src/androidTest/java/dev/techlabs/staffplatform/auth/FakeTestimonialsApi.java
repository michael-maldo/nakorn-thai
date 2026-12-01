package dev.techlabs.staffplatform.auth;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.UUID;

public final class FakeTestimonialsApi {
    private final JsonArray entries = new JsonArray();
    private JsonObject settings = JsonParser.parseString(
            "{\"enabled\":false,\"maximum\":3,\"ordering\":\"NEWEST_SELECTED\",\"version\":0}").getAsJsonObject();
    public volatile int requests;

    public boolean handles(String path) { return path.startsWith("api/staff/restaurant/testimonials"); }

    public synchronized JsonObject request(String path, JsonObject body) {
        requests++;
        if (body != null) {
            if (path.endsWith("/settings")) {
                settings = body.deepCopy();
                settings.addProperty("version", settings.get("version").getAsLong() + 1);
            } else if (path.endsWith("/testimonials")) {
                JsonObject item = body.deepCopy();
                item.addProperty("id", UUID.randomUUID().toString());
                item.addProperty("permissionStatus", "ELIGIBLE");
                item.addProperty("selected", false);
                entries.add(item);
            } else {
                JsonObject entry = entries.get(0).getAsJsonObject();
                if (path.endsWith("/selection")) entry.add("selected", body.get("selected"));
                if (path.endsWith("/withdraw")) {
                    entry.addProperty("selected", false);
                    entry.addProperty("permissionStatus", "WITHDRAWN");
                }
                if (path.endsWith("/delete")) entries.remove(0);
            }
        }
        var preview = new JsonArray();
        entries.forEach(item -> {
            if (item.getAsJsonObject().get("selected").getAsBoolean()) preview.add(item.deepCopy());
        });
        var result = new JsonObject();
        result.add("entries", entries.deepCopy());
        result.add("settings", settings.deepCopy());
        result.add("preview", preview);
        return result;
    }
}
