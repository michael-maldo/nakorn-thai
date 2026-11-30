package dev.techlabs.staffplatform.shared.network;

import com.google.gson.JsonObject;
import java.util.Map;
import retrofit2.Call;
import retrofit2.http.*;

/** Uses the same origin, cookie jar and TLS policy as identity requests. */
public interface ProtectedApi {
  @GET Call<okhttp3.ResponseBody> menuRead(@Url String path, @Header("Authorization") String bearer);
  @GET Call<com.google.gson.JsonArray> getArray(@Url String path, @Header("Authorization") String bearer);
  @Multipart @POST Call<okhttp3.ResponseBody> upload(@Url String path, @Header("Authorization") String bearer,
      @HeaderMap Map<String,String> headers, @PartMap Map<String,okhttp3.RequestBody> fields,
      @Part okhttp3.MultipartBody.Part file);
  @Streaming @GET Call<okhttp3.ResponseBody> media(@Url String path);
  @DELETE Call<JsonObject> delete(@Url String path, @Header("Authorization") String bearer,
      @HeaderMap Map<String, String> headers);
  @POST Call<JsonObject> post(@Url String path, @Header("Authorization") String bearer,
      @HeaderMap Map<String, String> headers, @Body JsonObject body);
  @PATCH Call<JsonObject> patch(@Url String path, @Header("Authorization") String bearer,
      @HeaderMap Map<String, String> headers, @Body JsonObject body);
  @PATCH Call<JsonObject> patchRaw(@Url String path, @Header("Authorization") String bearer,
      @HeaderMap Map<String, String> headers, @Body okhttp3.RequestBody body);
  @GET Call<JsonObject> get(@Url String path, @Header("Authorization") String bearer);
  @PUT Call<JsonObject> put(@Url String path, @Header("Authorization") String bearer,
      @HeaderMap Map<String, String> headers, @Body JsonObject body);
}
