package dev.techlabs.staffplatform.features.googlereviews;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import java.util.ArrayList;
import java.util.List;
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
    JsonObject status, settings, selected;
    GoogleReviewsDiagnostics diagnostics = GoogleReviewsDiagnostics.CHECKING;
    boolean checkingStatus;
    final List<JsonObject> reviews = new ArrayList<>();
    List<JsonObject> locations;
    String query = "", error, notice, authorizationUrl;
    int tab = -1, stars, sort, page;
    boolean loadingReviews, hasMore, busy, active;
    private final Runnable search = () -> loadReviews(0);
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
        queryGeneration++;
        status = settings = selected = null;
        diagnostics = GoogleReviewsDiagnostics.CHECKING;
        checkingStatus = false;
        reviews.clear();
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
        main.removeCallbacks(search);
        clearReviews();
        locations = null;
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
        String oldState = connection();
        String previousLocation = text(status, "location");
        status = result;
        String location = text(result, "location");
        if (tab < 0 || !previousLocation.isEmpty() && location.isEmpty()) tab = location.isEmpty() ? 1 : 0;
        else if (previousLocation.isEmpty() && !location.isEmpty() && tab == 1 && connectable()) tab = 0;
        if (!previousLocation.equals(location)) page = 0;
        if (!previousLocation.equals(location) || !connectable() || !active
                || connection().equals("EXPIRED") || connection().equals("DISCONNECTED")
                || result.has("snapshotAvailable") && !flag(result, "snapshotAvailable")) clearReviews();
        if (oldState.equals("SYNCING") && !connection().equals("SYNCING")) selected = null;
        if (tab == 0 && !loadingReviews && !connection().equals("SYNCING")) loadReviews(page);
        if (tab == 2 && !busy && settings == null) loadWebsite();
        if (active && tab == 1 && connection().equals("LOCATION_REQUIRED") && locations == null && !busy) loadLocations();
        main.removeCallbacks(poll);
        if (active) main.postDelayed(poll, connection().equals("SYNCING") ? 1500 : 60_000);
        changed();
    }

    private void clearReviews() {
        queryGeneration++;
        loadingReviews = hasMore = false;
        reviews.clear();
        selected = null;
    }

    String connection() { return text(status, "state"); }
    boolean allowed() { return key != null; }
    boolean connectable() { return diagnostics == GoogleReviewsDiagnostics.READY; }

    void setTab(int index) {
        if (tab == index) return;
        tab = index;
        if (index == 0 && !loadingReviews) loadReviews(0);
        if (index == 2 && settings == null) loadWebsite();
        changed();
    }

    void setSearch(String value) {
        if (query.equals(value)) return;
        query = value;
        queryGeneration++;
        loadingReviews = false;
        main.removeCallbacks(search);
        main.postDelayed(search, 300);
    }

    void filters(int stars, int sort) {
        this.stars = stars;
        this.sort = sort;
        main.removeCallbacks(search);
        loadReviews(0);
    }

    void loadReviews(int requestedPage) {
        if (!active || !allowed() || tab != 0 || !connectable()) return;
        int generation = ++queryGeneration;
        loadingReviews = true;
        changed();
        call(GET, reviewPath(query, 0, stars, sort, requestedPage), null, result -> {
            if (generation != queryGeneration) return;
            loadingReviews = false;
            reviews.clear();
            JsonObject previousSelection = selected;
            selected = null;
            if (requestedPage > 0 && result.getAsJsonArray("reviews").isEmpty()) {
                loadReviews(0);
                return;
            }
            for (JsonElement item : result.getAsJsonArray("reviews")) {
                JsonObject review = item.getAsJsonObject();
                reviews.add(review);
                if (previousSelection != null && text(previousSelection, "id").equals(text(review, "id"))) selected = review;
            }
            page = requestedPage;
                hasMore = flag(result, "hasMore");
            changed();
        }, () -> {
            if (generation != queryGeneration) return;
            clearReviews();
            error = "Could not load reviews. Try refreshing.";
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

    void sync() {
        action(POST, REVIEWS + "/sync", new JsonObject(), this::acceptStatus,
                "Could not start review synchronization. Try again.");
    }

    void disconnect() {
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
