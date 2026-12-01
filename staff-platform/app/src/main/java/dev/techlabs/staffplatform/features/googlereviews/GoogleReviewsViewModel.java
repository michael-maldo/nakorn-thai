package dev.techlabs.staffplatform.features.googlereviews;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import static dev.techlabs.staffplatform.features.googlereviews.GoogleReviewsRepository.*;
import static dev.techlabs.staffplatform.features.googlereviews.GoogleReviewsRepository.Method.*;

public final class GoogleReviewsViewModel extends AndroidViewModel {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final GoogleReviewsRepository repository;
    private final AutoCloseable sessionObserver;
    private String key;
    private int queryGeneration;
    final MutableLiveData<Integer> changes = new MutableLiveData<>(0);
    JsonObject status, settings, selected, reviewSummary;
    GoogleReviewsDiagnostics diagnostics = GoogleReviewsDiagnostics.CHECKING;
    boolean checkingStatus;
    final List<JsonObject> reviews = new ArrayList<>();
    List<JsonObject> locations;
    String query = "", error, notice, authorizationUrl;
    int tab = -1, stars, sort, page;
    boolean loadingReviews, pageExpired, busy, active;
    String nextCursor;
    private final Runnable expirePage = () -> {
        clearReviews();
        pageExpired = true;
        changed();
    };
    private final Runnable poll = this::reloadStatus;

    public GoogleReviewsViewModel(Application app) {
        super(app);
        repository = new GoogleReviewsRepository(((StaffPlatformApplication) app).sessions());
        key = repository.sessionKey();
        sessionObserver = repository.observeSession(() -> main.post(this::checkSession));
    }

    private void checkSession() {
        String current = repository.sessionKey();
        if (Objects.equals(current, key)) return;
        key = current;
        clearReviews();
        status = settings = null;
        diagnostics = GoogleReviewsDiagnostics.CHECKING;
        checkingStatus = false;
        locations = null;
        error = notice = authorizationUrl = null;
        busy = loadingReviews = false;
        page = 0;
        tab = -1;
        changed();
        if (active && key != null) reloadStatus();
    }

    void resume() {
        active = true;
        checkSession();
        if (key == null) return;
        reloadStatus();
    }

    void pause() {
        active = false;
        main.removeCallbacks(poll);
        clearReviews();
        locations = null;
        changed();
    }

    private void reloadStatus() {
        main.removeCallbacks(poll);
        String expected = key;
        if (expected == null || checkingStatus) return;
        checkingStatus = true;
        changed();
        repository.readStatus(expected).whenComplete((result, problem) -> main.post(() -> {
            if (!expected.equals(key) || !expected.equals(repository.sessionKey())) return;
            checkingStatus = false;
            if (problem != null || result == null || result.status == null) {
                diagnostics = result != null && result.diagnostic != null
                        ? result.diagnostic : GoogleReviewsDiagnostics.fromFailure(problem);
                clearReviews();
                status = null;
                if (tab < 0) tab = 1;
                if (active) main.postDelayed(poll, 60_000);
                changed();
            } else {
                acceptStatus(result.status);
            }
        }));
    }

    private void acceptStatus(JsonObject result) {
        diagnostics = GoogleReviewsDiagnostics.fromStatus(result);
        if (diagnostics == GoogleReviewsDiagnostics.ENDPOINT_UNAVAILABLE) {
            clearReviews();
            status = null;
            if (tab < 0) tab = 1;
            if (active) main.postDelayed(poll, 60_000);
            changed();
            return;
        }
        String previousGeneration = text(status, "generation");
        String previousLocation = text(status, "location");
        status = result;
        String location = text(result, "location");
        if (tab < 0 || !previousLocation.isEmpty() && location.isEmpty()) tab = location.isEmpty() ? 1 : 0;
        else if (previousLocation.isEmpty() && !location.isEmpty() && tab == 1 && connectable()) tab = 0;
        if (!previousLocation.equals(location) || !previousGeneration.equals(text(result, "generation"))
                || !connectable() || !active || connection().equals("EXPIRED") || connection().equals("DISCONNECTED"))
            clearReviews();
        if (tab == 2 && !busy && settings == null) loadWebsite();
        if (active && tab == 1 && connection().equals("LOCATION_REQUIRED") && locations == null && !busy) loadLocations();
        main.removeCallbacks(poll);
        if (active) main.postDelayed(poll, 60_000);
        changed();
    }

    private void clearReviews() {
        queryGeneration++;
        main.removeCallbacks(expirePage);
        loadingReviews = pageExpired = false;
        reviews.clear();
        selected = reviewSummary = null;
        nextCursor = null;
        page = 0;
    }

    String connection() { return text(status, "state"); }
    boolean allowed() { return key != null; }
    boolean connectable() { return diagnostics == GoogleReviewsDiagnostics.READY; }

    void setTab(int index) {
        if (tab == index) return;
        clearReviews();
        tab = index;
        if (index == 2 && settings == null) loadWebsite();
        changed();
    }

    void setSearch(String value) {
        if (query.equals(value)) return;
        query = value;
        selected = null;
        changed();
    }

    List<JsonObject> visibleReviews() {
        String term = query.strip().toLowerCase(Locale.ROOT);
        List<JsonObject> matches = new ArrayList<>();
        for (JsonObject review : reviews) {
            if ((stars == 0 || number(review, "stars") == stars)
                    && (term.isEmpty() || text(review, "reviewer").toLowerCase(Locale.ROOT).contains(term)
                        || text(review, "comment").toLowerCase(Locale.ROOT).contains(term)))
                matches.add(review);
        }
        return matches;
    }

    void filters(int stars, int sort) {
        this.stars = stars;
        selected = null;
        if (this.sort != sort) clearReviews();
        this.sort = sort;
        changed();
    }

    boolean canLoadReviews() {
        return active && allowed() && tab == 0 && connectable() && !loadingReviews && !busy
                && !text(status, "location").isEmpty() && !connection().equals("EXPIRED");
    }

    void loadReviews(boolean next) {
        if (!canLoadReviews() || next && nextCursor == null) return;
        String cursor = next ? nextCursor : null;
        int requestedPage = next ? page + 1 : 1;
        clearReviews();
        int generation = queryGeneration;
        loadingReviews = true;
        error = null;
        changed();
        long requestedAt = SystemClock.elapsedRealtime();
        call(POST, REVIEWS + "/page", pageRequest(sort, cursor), result -> {
            if (generation != queryGeneration) return;
            loadingReviews = false;
            if (!text(status, "generation").equals(text(result, "generation"))) {
                pageExpired = true;
                reloadStatus();
                changed();
                return;
            }
            // Deduct the round trip so transport delay never extends the server's display window.
            long displayForMs = number(result, "displayForMs") - (SystemClock.elapsedRealtime() - requestedAt);
            if (displayForMs <= 0) {
                pageExpired = true;
                changed();
                return;
            }
            for (JsonElement item : result.getAsJsonArray("reviews")) reviews.add(item.getAsJsonObject());
            reviewSummary = new JsonObject();
            reviewSummary.add("rating", result.get("rating"));
            reviewSummary.add("totalReviews", result.get("totalReviews"));
            nextCursor = text(result, "nextCursor");
            if (nextCursor.isEmpty()) nextCursor = null;
            page = requestedPage;
            main.postDelayed(expirePage, displayForMs);
            changed();
        }, () -> {
            if (generation != queryGeneration) return;
            clearReviews();
            error = "Could not load that page. Wait briefly, then load reviews again.";
            reloadStatus();
            changed();
        });
    }

    void select(JsonObject review) {
        selected = review;
        changed();
    }

    void connect() {
        if (!connectable() || checkingStatus) return;
        action(POST, GOOGLE + "/connect", new JsonObject(), result -> {
            authorizationUrl = text(result, "authorizationUrl");
            reloadStatus();
            changed();
        }, "Could not start Google authorization. Check the integration configuration.");
    }

    void finish() {
        action(POST, GOOGLE + "/complete", new JsonObject(), result -> {
            locations = null;
            acceptStatus(result);
        },
                "Could not complete Google authorization. Try again.");
    }

    void disconnect() {
        clearReviews();
        action(POST, GOOGLE + "/disconnect", new JsonObject(), result -> {
            if (!flag(result, "revokedAtGoogle")) notice = "Disconnected here. Remove access in your Google Account to complete revocation.";
            locations = null;
            reloadStatus();
        }, "Could not disconnect Google. Try again.");
    }

    void loadLocations() {
        action(GET, GOOGLE + "/locations", null, result -> {
            locations = new ArrayList<>();
            for (JsonElement item : result.getAsJsonArray("locations")) locations.add(item.getAsJsonObject());
            changed();
        }, "Could not load Google locations. Check access and API approval.");
    }

    void chooseLocation(String resource) {
        JsonObject body = new JsonObject();
        body.addProperty("resource", resource);
        action(PUT, GOOGLE + "/location", body, result -> {
            locations = null;
            acceptStatus(result);
        }, "Could not select that location. Check access and try again.");
    }

    private void loadWebsite() {
        call(GET, REVIEWS + "/display-settings", null, result -> {
            settings = result;
            changed();
        }, () -> {
            error = "Could not load website display settings.";
            changed();
        });
    }

    void saveSettings(int maximum, boolean rotate) {
        JsonObject body = new JsonObject();
        body.addProperty("enabled", false);
        body.addProperty("maximum", maximum);
        body.addProperty("ordering", rotate ? "ROTATE" : "NEWEST_SELECTED");
        action(PUT, REVIEWS + "/display-settings", body, result -> {
            settings = result;
            changed();
        }, "Could not save website display settings. Try again.");
    }

    private void action(Method method, String path, JsonObject body, Consumer<JsonObject> success, String failure) {
        if (busy || !allowed()) return;
        busy = true;
        error = notice = null;
        changed();
        call(method, path, body, result -> {
            busy = false;
            success.accept(result);
            changed();
        }, () -> {
            busy = false;
            error = failure;
            changed();
        });
    }

    private void call(Method method, String path, JsonObject body, Consumer<JsonObject> success, Runnable failure) {
        String expected = key;
        if (expected == null) return;
        repository.call(expected, method, path, body).whenComplete((value, problem) -> main.post(() -> {
            if (!expected.equals(key) || !expected.equals(repository.sessionKey())) return;
            if (problem == null && value != null) success.accept(value);
            else failure.run();
        }));
    }

    void refresh() {
        error = null;
        reloadStatus();
        if (tab == 2 && settings == null) loadWebsite();
    }

    private void changed() {
        Integer value = changes.getValue();
        changes.setValue(value == null ? 0 : value + 1);
    }

    static String text(JsonObject object, String key) {
        return object == null || !object.has(key) || object.get(key).isJsonNull() ? "" : object.get(key).getAsString();
    }

    static boolean flag(JsonObject object, String key) { return Boolean.parseBoolean(text(object, key)); }
    static int number(JsonObject object, String key) {
        String value = text(object, key);
        return value.isEmpty() ? 0 : Integer.parseInt(value);
    }

    @Override protected void onCleared() {
        main.removeCallbacksAndMessages(null);
        key = null;
        try { sessionObserver.close(); } catch (Exception ignored) {}
    }
}
