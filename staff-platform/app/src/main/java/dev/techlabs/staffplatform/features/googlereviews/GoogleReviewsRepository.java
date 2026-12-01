package dev.techlabs.staffplatform.features.googlereviews;

import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

final class GoogleReviewsRepository {
    static final String GOOGLE = "api/staff/restaurant/integrations/google";
    static final String REVIEWS = "api/staff/restaurant/google-reviews";
    private static final String CSRF = "api/staff/restaurant/csrf";
    private final SessionManager sessions;

    enum Method { GET, PUT, POST, PATCH }

    GoogleReviewsRepository(SessionManager sessions) { this.sessions = sessions; }

    String sessionKey() { return sessions.adminSessionKey(); }
    AutoCloseable observeSession(Runnable listener) { return sessions.observe(listener); }

    static final class StatusRead {
        final JsonObject status;
        final GoogleReviewsDiagnostics diagnostic;

        StatusRead(JsonObject status, GoogleReviewsDiagnostics diagnostic) {
            this.status = status;
            this.diagnostic = diagnostic;
        }
    }

    CompletableFuture<StatusRead> readStatus(String key) {
        return sessions.authorized(key, (api, bearer) -> {
            try {
                return new StatusRead(api.protectedJson(GOOGLE + "/status", CSRF, bearer, null,
                        () -> key.equals(sessionKey())), null);
            } catch (ApiFailure denied) {
                if (denied.status != 401 && denied.status != 403) throw denied;
                // Tell feature-route rejection apart from a stale staff session. An unverified
                // staff identity still follows the shared session manager's revalidation path.
                try {
                    var user = api.me(bearer.substring("Bearer ".length()));
                    if (user != null && user.enabled && "ADMIN".equals(user.role)) {
                        return new StatusRead(null, denied.status == 401
                                ? GoogleReviewsDiagnostics.ROUTE_UNAUTHORIZED : GoogleReviewsDiagnostics.ACCESS_DENIED);
                    }
                } catch (IOException ignored) {
                    // Preserve the original authorization error for the session manager.
                }
                throw denied;
            }
        });
    }

    CompletableFuture<JsonObject> call(String key, Method method, String path, JsonObject body) {
        return sessions.authorized(key, (api, bearer) -> {
            java.util.function.BooleanSupplier allowed = () -> key.equals(sessionKey());
            switch (method) {
                case POST: return api.protectedPost(path, CSRF, bearer, body, allowed);
                case PATCH: return api.protectedPatch(path, CSRF, bearer, body, allowed);
                default: return api.protectedJson(path, CSRF, bearer, body, allowed);
            }
        });
    }

    static JsonObject pageRequest(int sort, String cursor) {
        JsonObject request = new JsonObject();
        request.addProperty("order", new String[]{"RECENT", "HIGHEST", "LOWEST"}[sort]);
        if (cursor != null) request.addProperty("cursor", cursor);
        return request;
    }
}
