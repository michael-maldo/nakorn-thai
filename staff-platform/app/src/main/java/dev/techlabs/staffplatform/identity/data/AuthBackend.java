package dev.techlabs.staffplatform.identity.data;

import java.io.IOException;

/** Synchronous API contract; SessionManager invokes this only on its serialized I/O executor. */
public interface AuthBackend {
  Session login(String username, String password) throws IOException;
  Session refresh() throws IOException;
  Session.User me(String accessToken) throws IOException;
  void logout() throws IOException;
  boolean hasRefresh();
  void clearCredentials();
  default com.google.gson.JsonArray protectedArray(String path, String bearer,
      java.util.function.BooleanSupplier allowed) throws IOException {
    throw new IOException("Protected array API unavailable.");
  }
  default void protectedUpload(String path, String csrfPath, String bearer, java.util.Map<String,String> fields,
      byte[] file, String mime, java.util.function.BooleanSupplier allowed) throws IOException {
    throw new IOException("Protected upload unavailable.");
  }
  default byte[] menuMedia(String path, java.util.function.BooleanSupplier allowed) throws IOException {
    throw new IOException("Menu media unavailable.");
  }
  default void protectedDelete(String path, String csrfPath, String bearer,
      java.util.function.BooleanSupplier allowed) throws IOException {
    throw new IOException("Protected DELETE is unavailable.");
  }
  default com.google.gson.JsonObject protectedPatch(String path, String csrfPath,
      String bearer, com.google.gson.JsonObject body, java.util.function.BooleanSupplier allowed) throws IOException {
    throw new IOException("Protected PATCH is unavailable.");
  }
  default com.google.gson.JsonObject protectedPost(String path, String csrfPath,
      String bearer, com.google.gson.JsonObject body, java.util.function.BooleanSupplier allowed) throws IOException {
    throw new IOException("Protected POST is unavailable.");
  }
  default com.google.gson.JsonObject protectedJson(String path, String csrfPath,
      String bearer, com.google.gson.JsonObject body, java.util.function.BooleanSupplier allowed) throws IOException {
    throw new IOException("Protected API is unavailable.");
  }
}
