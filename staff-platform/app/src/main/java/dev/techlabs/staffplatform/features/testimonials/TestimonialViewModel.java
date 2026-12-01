package dev.techlabs.staffplatform.features.testimonials;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import java.util.Objects;

public final class TestimonialViewModel extends AndroidViewModel {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<Integer> changes = new MutableLiveData<>(0);
    private final TestimonialRepository repository;
    private final AutoCloseable subscription;
    private String session;
    JsonObject workspace;
    boolean busy;
    String error;
    int savedDraft;

    public TestimonialViewModel(Application application) {
        super(application);
        repository = new TestimonialRepository(((StaffPlatformApplication) application).sessions());
        session = repository.key();
        subscription = repository.observe(() -> main.post(this::checkSession));
    }

    LiveData<Integer> changes() { return changes; }
    boolean allowed() { return session != null && session.equals(repository.key()); }

    private void checkSession() {
        String next = repository.key();
        if (Objects.equals(session, next)) return;
        session = next;
        workspace = null;
        error = null;
        busy = false;
        savedDraft++;
        publish();
        refresh();
    }

    void refresh() { request("", null, false); }
    void create(JsonObject request) { request("", request, true); }
    void save(JsonObject request) { request("/settings", request, false); }
    void change(String id, String action, JsonObject request) {
        request("/" + id + "/" + action, request, false);
    }

    private void request(String path, JsonObject request, boolean created) {
        if (!allowed() || busy) return;
        String expected = session;
        busy = true;
        error = null;
        publish();
        repository.request(expected, path, request).whenComplete((result, failure) -> main.post(() -> {
            if (!expected.equals(session) || !allowed()) return;
            busy = false;
            if (failure == null && result != null) {
                workspace = result;
                if (created) savedDraft++;
            } else {
                error = request == null ? "Could not load testimonials."
                        : "Could not save the change. Check permissions, dates and fields, then refresh.";
            }
            publish();
        }));
    }

    private void publish() { changes.setValue(changes.getValue() + 1); }

    @Override protected void onCleared() {
        session = null;
        main.removeCallbacksAndMessages(null);
        try { subscription.close(); } catch (Exception ignored) { }
    }
}
