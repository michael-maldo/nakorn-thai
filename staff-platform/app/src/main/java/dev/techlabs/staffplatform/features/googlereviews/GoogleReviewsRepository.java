package dev.techlabs.staffplatform.features.googlereviews;

import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import okhttp3.HttpUrl;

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

    static String reviewPath(String search, int publication, int stars, int sort, int page) {
        String path = new HttpUrl.Builder().scheme("https").host("localhost")
                .addPathSegments(REVIEWS)
                .addQueryParameter("query", search)
                .addQueryParameter("publication", new String[]{"all", "featured", "unfeatured"}[publication])
                .addQueryParameter("stars", Integer.toString(stars))
                .addQueryParameter("sort", new String[]{"newest", "oldest", "highest", "lowest"}[sort])
                .addQueryParameter("page", Integer.toString(page)).build().encodedQuery();
        return REVIEWS + "?" + path;
    }
}
