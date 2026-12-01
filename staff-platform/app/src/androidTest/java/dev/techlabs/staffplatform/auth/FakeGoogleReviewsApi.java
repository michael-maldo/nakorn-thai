package dev.techlabs.staffplatform.auth;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import okhttp3.HttpUrl;

public final class FakeGoogleReviewsApi {
    public volatile String state = "CONNECTED";
    public volatile String configurationStatus = "READY";
    public volatile int statusCode;
    public volatile boolean hasRating = true;
    public volatile boolean featured, failPublication;
    public volatile CountDownLatch saving, release;
    public volatile String lastQuery = "";
    public volatile int reads, syncRequests;
    private JsonObject settings = object("{\"enabled\":false,\"maximum\":6,\"ordering\":\"NEWEST_SELECTED\"}");

    public boolean handles(String path) {
        return path.startsWith("api/staff/restaurant/google-reviews")
                || path.startsWith("api/staff/restaurant/integrations/google/");
    }

    public JsonObject readOrPut(String path, JsonObject body) throws IOException {
        reads++;
        if (path.endsWith("/status")) {
            if (statusCode != 0) throw new dev.techlabs.staffplatform.shared.network.ApiFailure(statusCode, "Fixture status");
            return status();
        }
        if (path.endsWith("/display-settings")) return body == null ? settings.deepCopy() : (settings = body.deepCopy());
        if (path.endsWith("/preview")) {
            JsonObject result = new JsonObject();
            JsonArray reviews = new JsonArray();
            if (featured) reviews.add(review());
            result.add("reviews", reviews);
            return result;
        }
        JsonObject result = new JsonObject();
        JsonArray reviews = new JsonArray();
        lastQuery = path;
        HttpUrl url = HttpUrl.get("https://staff.example/" + path);
        String publication = url.queryParameter("publication");
        String query = url.queryParameter("query");
        String stars = url.queryParameter("stars");
        if ("CONNECTED".equals(state) && (!"featured".equals(publication) || featured)
                && (query == null || "test reviewer a test review.".contains(query.toLowerCase(java.util.Locale.ROOT)))
                && (stars == null || "0".equals(stars) || "5".equals(stars))) reviews.add(review());
        result.add("reviews", reviews);
        result.addProperty("featuredCount", featured ? 1 : 0);
        result.addProperty("hasMore", false);
        return result;
    }

    public JsonObject publish(JsonObject body) throws IOException {
        if (saving != null) saving.countDown();
        try {
            if (release != null && !release.await(5, TimeUnit.SECONDS)) throw new IOException("Fixture timed out.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Fixture interrupted.");
        }
        if (failPublication) throw new IOException("Fixture rejected publication.");
        featured = body.get("featured").getAsBoolean();
        return body;
    }

    public JsonObject post(String path) {
        if (path.endsWith("/sync")) {
            state = "SYNCING";
            syncRequests++;
        }
        if (path.endsWith("/disconnect")) {
            state = "DISCONNECTED";
            return object("{\"revokedAtGoogle\":true}");
        }
        return status();
    }

    private JsonObject status() {
        JsonObject result = object("{\"configured\":true,\"publicUseApproved\":false}");
        result.addProperty("state", state);
        result.addProperty("configured", "READY".equals(configurationStatus));
        result.addProperty("configurationStatus", configurationStatus);
        result.addProperty("featuredCount", featured ? 1 : 0);
        if (!"DISCONNECTED".equals(state)) {
            result.addProperty("location", "accounts/1/locations/2");
            result.addProperty("businessName", "Test Restaurant");
            result.addProperty("totalReviews", 1);
            if (hasRating) result.addProperty("rating", 4.599999904632568);
        }
        return result;
    }

    private JsonObject review() {
        JsonObject item = object("{\"id\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"reviewer\":\"Test reviewer\","
                + "\"stars\":5,\"comment\":\"A test review.\",\"created\":\"2026-01-01T10:00:00Z\","
                + "\"updated\":\"2026-01-01T10:00:00Z\",\"attribution\":\"Google\"}");
        item.addProperty("featured", featured);
        return item;
    }

    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
}
