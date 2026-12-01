package dev.techlabs.staffplatform.features.testimonials;

import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

final class TestimonialRepository {
    private static final String ROOT = "api/staff/restaurant/testimonials";
    private static final String CSRF = "api/staff/restaurant/csrf";
    private final SessionManager sessions;

    TestimonialRepository(SessionManager sessions) { this.sessions = sessions; }

    String key() { return sessions.adminSessionKey(); }
    AutoCloseable observe(Runnable callback) { return sessions.observe(callback); }

    CompletableFuture<JsonObject> request(String key, String path, JsonObject body) {
        return sessions.authorized(key, (api, bearer) -> {
            BooleanSupplier allowed = () -> key.equals(key());
            if (body == null || path.equals("/settings"))
                return api.protectedJson(ROOT + path, CSRF, bearer, body, allowed);
            return api.protectedPost(ROOT + path, CSRF, bearer, body, allowed);
        });
    }
}
