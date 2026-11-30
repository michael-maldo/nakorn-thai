package dev.techlabs.staffplatform.identity.data;

import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Reuses the existing staff Retrofit/OkHttp, CSRF and origin-bound refresh-cookie protocol. */
public final class HttpAuthBackend implements AuthBackend {
  private final IdentityApi api;
  private final SessionCookieJar cookies;
  private final SessionFlags flags;
  private ProtectedApi protectedApi;
  private HttpUrl mediaOrigin;

  public HttpAuthBackend(String baseUrl, CredentialStore storage, SessionFlags flags) {
    HttpUrl origin = HttpUrl.get(baseUrl);
    if (!origin.isHttps() || !origin.username().isEmpty() || !origin.password().isEmpty()
        || origin.query() != null || origin.fragment() != null)
      throw new IllegalArgumentException("Backend requires an HTTPS base URL without credentials or query.");
    mediaOrigin = origin;
    cookies = new SessionCookieJar(storage, origin);
    this.flags = flags;
    OkHttpClient client = new OkHttpClient.Builder().cookieJar(cookies)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS).build();
    Retrofit retrofit = new Retrofit.Builder().baseUrl(baseUrl).client(client)
        .addConverterFactory(GsonConverterFactory.create()).build();
    api = retrofit.create(IdentityApi.class);
    protectedApi = retrofit.create(ProtectedApi.class);
  }

  // Package-local transport seam for mock HTTP tests; production always uses the HTTPS constructor.
  HttpAuthBackend(IdentityApi api, SessionCookieJar cookies, SessionFlags flags) {
    this.api = api; this.cookies = cookies; this.flags = flags;
  }

  private Map<String,String> csrf() throws IOException {
    IdentityApi.Csrf csrf = HttpResult.execute(api.csrf());
    if (csrf == null || csrf.headerName == null || csrf.token == null || csrf.token.isEmpty()
        || !csrf.headerName.equalsIgnoreCase("X-CSRF-TOKEN"))
      throw new IOException("Backend security token unavailable.");
    return Collections.singletonMap(csrf.headerName, csrf.token);
  }
  public Session login(String username, String password) throws IOException {
    return HttpResult.execute(api.login(csrf(), Map.of("username", username, "password", password)));
  }
  public Session refresh() throws IOException {
    if (flags.refreshUncertain())
      throw new IOException("Refresh outcome is unconfirmed. Sign out before signing in again; no refresh was replayed.");
    Map<String,String> headers = csrf(); // Failure here has not sent a rotating refresh request.
    flags.refreshUncertain(true);
    try {
      Session result = HttpResult.execute(api.refresh(headers, Collections.emptyMap()));
      flags.refreshUncertain(false);
      return result;
    } catch (ApiFailure failure) {
      if (failure.status >= 400 && failure.status < 500) flags.refreshUncertain(false);
      throw failure;
    }
    // I/O failure keeps the durable uncertainty marker: never replay a possibly consumed cookie.
  }
  public Session.User me(String accessToken) throws IOException {
    return HttpResult.execute(api.me("Bearer " + accessToken));
  }
  public void logout() throws IOException {
    HttpResult.execute(api.logout(csrf(), Collections.emptyMap()));
    clearCredentials();
  }
  HttpAuthBackend(IdentityApi api, SessionCookieJar cookies, SessionFlags flags, ProtectedApi protectedApi) {
    this(api, cookies, flags);
    this.protectedApi = protectedApi;
  }

  @Override public com.google.gson.JsonObject protectedJson(String path, String csrfPath,
      String bearer, com.google.gson.JsonObject body, java.util.function.BooleanSupplier allowed) throws IOException {
    return protectedRequest(path, csrfPath, bearer, body, allowed, false);
  }
  @Override public com.google.gson.JsonObject protectedPost(String path, String csrfPath,
      String bearer, com.google.gson.JsonObject body, java.util.function.BooleanSupplier allowed) throws IOException {
    return protectedRequest(path, csrfPath, bearer, body, allowed, true);
  }
  private com.google.gson.JsonObject protectedRequest(String path, String csrfPath,
      String bearer, com.google.gson.JsonObject body, java.util.function.BooleanSupplier allowed,
      boolean post) throws IOException {
    boolean staffPath=path.startsWith("api/staff/")&&!path.contains("..")
        &&csrfPath.startsWith("api/staff/")&&!csrfPath.contains("..");
    boolean identityUsers=csrfPath.equals("api/identity/csrf")&&body!=null
        &&(post?path.equals("api/identity/users"):
          path.matches("api/identity/users/[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"));
    boolean availabilityRead = body == null && path.equals("api/restaurant/availability");
    if(protectedApi==null||(!staffPath&&!identityUsers&&!availabilityRead))
      throw new IOException("Protected API is unavailable.");
    if (!allowed.getAsBoolean()) throw new ApiFailure(401, "Session changed.");
    if (body == null) {
      if (MenuReadDiagnostics.handles(path))
        return MenuReadDiagnostics.read(protectedApi.menuRead(path, bearer), path, false).getAsJsonObject();
      return HttpResult.execute(protectedApi.get(path, bearer));
    }
    com.google.gson.JsonObject token = HttpResult.execute(protectedApi.get(csrfPath, bearer));
    if (token == null || !token.has("headerName") || !token.has("token")
        || !"X-CSRF-TOKEN".equalsIgnoreCase(token.get("headerName").getAsString())
        || token.get("token").getAsString().isEmpty())
      throw new IOException("Backend security token unavailable.");
    if (!allowed.getAsBoolean()) throw new ApiFailure(401, "Session changed.");
    Map<String, String> headers =
        Collections.singletonMap(token.get("headerName").getAsString(), token.get("token").getAsString());
    return HttpResult.execute(post ? protectedApi.post(path, bearer, headers, body)
        : protectedApi.put(path, bearer, headers, body));
  }
  @Override public com.google.gson.JsonObject protectedPatch(String path,String csrfPath,String bearer,
      com.google.gson.JsonObject body,java.util.function.BooleanSupplier allowed)throws IOException {
    boolean order = path.matches("api/staff/orders/[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}/status")
        && csrfPath.equals("api/staff/orders/csrf");
    boolean reservation = path.matches("api/staff/reservations/[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
        && csrfPath.equals("api/reservations/csrf");
    boolean timekeeping = path.matches("api/staff/timekeeping/entries/[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
        && csrfPath.equals("api/staff/timekeeping/csrf");
    boolean googleReview = path.matches("api/staff/restaurant/google-reviews/[A-Za-z0-9_-]{43}/publication")
        && csrfPath.equals("api/staff/restaurant/csrf");
    if(protectedApi==null||(!order&&!reservation&&!timekeeping&&!googleReview)||body==null)throw new IOException("Invalid protected operation.");
    if(!allowed.getAsBoolean())throw new ApiFailure(401,"Session changed.");
    com.google.gson.JsonObject token=HttpResult.execute(protectedApi.get(csrfPath,bearer));
    if(token==null||!token.has("headerName")||!token.has("token")
        ||!"X-CSRF-TOKEN".equalsIgnoreCase(token.get("headerName").getAsString())
        ||token.get("token").getAsString().isEmpty())throw new IOException("Backend security token unavailable.");
    if(!allowed.getAsBoolean())throw new ApiFailure(401,"Session changed.");
    Map<String,String> headers=Collections.singletonMap(token.get("headerName").getAsString(),token.get("token").getAsString());
    if(timekeeping) {
      String json=new com.google.gson.GsonBuilder().serializeNulls().create().toJson(body);
      okhttp3.RequestBody payload=okhttp3.RequestBody.create(json,okhttp3.MediaType.get("application/json"));
      return HttpResult.execute(protectedApi.patchRaw(path,bearer,headers,payload));
    }
    return HttpResult.execute(protectedApi.patch(path,bearer,headers,body));
  }
  @Override public void protectedDelete(String path, String csrfPath, String bearer,
      java.util.function.BooleanSupplier allowed) throws IOException {
    if (protectedApi == null || !path.startsWith("api/staff/") || path.contains("..")
        || !csrfPath.startsWith("api/staff/") || csrfPath.contains(".."))
      throw new IOException("Protected API is unavailable.");
    if (!allowed.getAsBoolean()) throw new ApiFailure(401, "Session changed.");
    com.google.gson.JsonObject token = HttpResult.execute(protectedApi.get(csrfPath, bearer));
    if (token == null || !token.has("headerName") || !token.has("token")
        || !"X-CSRF-TOKEN".equalsIgnoreCase(token.get("headerName").getAsString())
        || token.get("token").getAsString().isEmpty())
      throw new IOException("Backend security token unavailable.");
    if (!allowed.getAsBoolean()) throw new ApiFailure(401, "Session changed.");
    HttpResult.execute(protectedApi.delete(path, bearer, Collections.singletonMap(
        token.get("headerName").getAsString(), token.get("token").getAsString())));
  }
  @Override public com.google.gson.JsonArray protectedArray(String path, String bearer,
      java.util.function.BooleanSupplier allowed) throws IOException {
    if (protectedApi == null || !(path.startsWith("api/staff/")&&!path.contains("..")
        ||path.equals("api/identity/users")))
      throw new IOException("Invalid protected path.");
    if (!allowed.getAsBoolean()) throw new ApiFailure(401, "Session changed.");
    if (MenuReadDiagnostics.handles(path))
      return MenuReadDiagnostics.read(protectedApi.menuRead(path, bearer), path, true).getAsJsonArray();
    try{return HttpResult.execute(protectedApi.getArray(path, bearer));}
    catch(com.google.gson.JsonParseException|IllegalStateException invalid){
      if(path.equals("api/identity/users"))throw new IOException("Invalid staff accounts response. Reload or contact an administrator.",invalid);
      throw invalid;
    }
  }
  @Override public void protectedUpload(String path, String csrfPath, String bearer, Map<String,String> fields,
      byte[] file, String mime, java.util.function.BooleanSupplier allowed) throws IOException {
    if (protectedApi == null || !path.matches("api/staff/menu/items/[a-f0-9-]{36}/image")
        || !"api/staff/menu/csrf".equals(csrfPath)) throw new IOException("Invalid menu upload path.");
    if (file != null && (file.length > 8 * 1024 * 1024 || !Arrays.asList("image/jpeg","image/png").contains(mime)))
      throw new IOException("Choose JPEG or PNG up to 8 MB.");
    if (!allowed.getAsBoolean()) throw new ApiFailure(401, "Session changed.");
    com.google.gson.JsonObject token = HttpResult.execute(protectedApi.get(csrfPath, bearer));
    if (token == null || !token.has("headerName") || !token.has("token")
        || !"X-CSRF-TOKEN".equalsIgnoreCase(token.get("headerName").getAsString())
        || token.get("token").getAsString().isEmpty()) throw new IOException("Backend security token unavailable.");
    Map<String,RequestBody> parts = new LinkedHashMap<>();
    for (Map.Entry<String,String> field : fields.entrySet())
      parts.put(field.getKey(), RequestBody.create(field.getValue(), MediaType.get("text/plain")));
    MultipartBody.Part photo = file == null ? null : MultipartBody.Part.createFormData("file", "photo",
        RequestBody.create(file, MediaType.get(mime)));
    if (!allowed.getAsBoolean()) throw new ApiFailure(401, "Session changed.");
    try (ResponseBody ignored = HttpResult.execute(protectedApi.upload(path, bearer,
        Collections.singletonMap(token.get("headerName").getAsString(), token.get("token").getAsString()), parts, photo))) { }
  }
  @Override public byte[] menuMedia(String path, java.util.function.BooleanSupplier allowed) throws IOException {
    if (path.startsWith("https://")) {
      HttpUrl url = HttpUrl.parse(path);
      if (url == null || mediaOrigin == null || !url.scheme().equals(mediaOrigin.scheme())
          || !url.host().equals(mediaOrigin.host()) || url.port()!=mediaOrigin.port()
          || !url.username().isEmpty() || !url.password().isEmpty() || url.query()!=null || url.fragment()!=null)
        throw new IOException("Only backend-origin menu media is supported.");
      path=url.encodedPath();
    }
    if(path.startsWith("/"))path=path.substring(1);
    if (protectedApi == null || !path.matches("media/menu/[a-f0-9-]{36}\\.jpg"))
      throw new IOException("Unsupported menu media URL.");
    if (!allowed.getAsBoolean()) throw new ApiFailure(401,"Session changed.");
    try (ResponseBody body = HttpResult.execute(protectedApi.media(path))) {
      if (body == null || body.contentLength() > 8 * 1024 * 1024) throw new IOException("Image too large.");
      java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
      byte[] buffer = new byte[8192]; int count;
      try (java.io.InputStream input = body.byteStream()) {
        while ((count = input.read(buffer)) != -1) {
          if (!allowed.getAsBoolean()) throw new ApiFailure(401,"Session changed.");
          if (output.size() + count > 8 * 1024 * 1024) throw new IOException("Image too large.");
          output.write(buffer,0,count);
        }
      }
      return output.toByteArray();
    }
  }
  public boolean hasRefresh() { return cookies.hasRefresh(); }
  public void clearCredentials() { cookies.clear(); flags.refreshUncertain(false); }
}
