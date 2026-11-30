package dev.techlabs.staffplatform.features.restaurantmenu.combos;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.identity.data.SessionManager;

import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

public interface ComboMealRepository {
    String sessionKey();
    AutoCloseable observe(Runnable callback);
    CompletableFuture<JsonArray> list(String key, boolean choices);
    CompletableFuture<JsonObject> get(String key, String id);
    CompletableFuture<JsonObject> write(String key, String id, JsonObject body, boolean preview);
    CompletableFuture<Void> delete(String key, String id, long version);
    CompletableFuture<byte[]> image(String key, String path);

    final class Backend implements ComboMealRepository {
        private static final String ROOT = "api/staff/menu/combos";
        private static final String CSRF = "api/staff/menu/csrf";
        private final SessionManager sessions;

        public Backend(SessionManager sessions) { this.sessions = sessions; }
        public String sessionKey() { return sessions.adminSessionKey(); }
        public AutoCloseable observe(Runnable callback) { return sessions.observe(callback); }
        private BooleanSupplier guard(String key) { return () -> key != null && key.equals(sessionKey()); }

        public CompletableFuture<JsonArray> list(String key, boolean choices) {
            return sessions.authorized(key,
                    (api, bearer) -> api.protectedArray(ROOT + (choices ? "/components" : ""), bearer, guard(key)));
        }

        public CompletableFuture<JsonObject> get(String key, String id) {
            return sessions.authorized(key,
                    (api, bearer) -> api.protectedJson(ROOT + "/" + id, CSRF, bearer, null, guard(key)));
        }

        public CompletableFuture<JsonObject> write(String key, String id, JsonObject body, boolean preview) {
            return sessions.authorized(key, (api, bearer) -> {
                if (preview || id == null)
                    return api.protectedPost(ROOT + (preview ? "/preview" : ""), CSRF, bearer, body, guard(key));
                return api.protectedJson(ROOT + "/" + id, CSRF, bearer, body, guard(key));
            });
        }

        public CompletableFuture<Void> delete(String key, String id, long version) {
            return sessions.authorized(key, (api, bearer) -> {
                api.protectedDelete(ROOT + "/" + id + "?version=" + version, CSRF, bearer, guard(key));
                return null;
            });
        }

        public CompletableFuture<byte[]> image(String key, String path) {
            return sessions.authorized(key, (api, bearer) -> api.menuMedia(path.substring(1), guard(key)));
        }
    }
}
