package dev.techlabs.staffplatform.auth;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class FakeGoogleReviewsApi {
    public volatile String state = "CONNECTED";
    public volatile String configurationStatus = "READY";
    public volatile int statusCode;
    public volatile boolean hasRating = true;
    public volatile boolean empty, failPage;
    public volatile long displayForMs = 120_000;
    public volatile CountDownLatch release;
    public volatile int reads, pageRequests;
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
        throw new IOException("Unexpected Google Reviews read.");
    }

    public JsonObject publish(JsonObject body) throws IOException {
        throw new dev.techlabs.staffplatform.shared.network.ApiFailure(403, "Fixture publication disabled");
    }

    public JsonObject post(String path, JsonObject body) throws IOException {
        if (path.endsWith("/page")) {
            pageRequests++;
            try {
                if (release != null && !release.await(5, TimeUnit.SECONDS)) throw new IOException("Fixture timed out");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Fixture interrupted");
            }
            if (failPage) throw new dev.techlabs.staffplatform.shared.network.ApiFailure(502, "Fixture page failed");
            var result = object("{\"generation\":\"fixture-generation\",\"totalReviews\":482}");
            result.addProperty("displayForMs", displayForMs);
            if (hasRating) result.addProperty("rating", 4.599999904632568);
            JsonArray reviews = new JsonArray();
            boolean next = body.has("cursor");
            if (!empty) reviews.add(review(next ? "Second reviewer" : "Test reviewer"));
            if (!next && !empty) result.addProperty("nextCursor", "fixture-next");
            result.add("reviews", reviews);
            return result;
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
        result.addProperty("generation", "fixture-generation");
        if (!"DISCONNECTED".equals(state)) {
            result.addProperty("location", "accounts/1/locations/2");
            result.addProperty("businessName", "Test Restaurant");
        }
        return result;
    }

    private JsonObject review(String reviewer) {
        JsonObject item = object("{\"id\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"reviewer\":\"Test reviewer\","
                + "\"stars\":5,\"comment\":\"A test review.\",\"created\":\"2026-01-01T10:00:00Z\","
                + "\"updated\":\"2026-01-01T10:00:00Z\",\"attribution\":\"Google\"}");
        item.addProperty("reviewer", reviewer);
        item.addProperty("featured", false);
        return item;
    }

    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
}
