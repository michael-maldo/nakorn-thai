package dev.techlabs.staffplatform.identity.data;

import java.util.Map;
import retrofit2.Call;
import retrofit2.http.*;

public interface IdentityApi {
  final class Csrf { public String headerName, token; }
  @GET("api/identity/csrf") Call<Csrf> csrf();
  @POST("api/identity/login") Call<Session> login(@HeaderMap Map<String,String> headers, @Body Map<String,String> body);
  @POST("api/identity/refresh") Call<Session> refresh(@HeaderMap Map<String,String> headers, @Body Map<String,String> body);
  @POST("api/identity/logout") Call<Void> logout(@HeaderMap Map<String,String> headers, @Body Map<String,String> body);
  @GET("api/identity/me") Call<Session.User> me(@Header("Authorization") String bearer);
}
