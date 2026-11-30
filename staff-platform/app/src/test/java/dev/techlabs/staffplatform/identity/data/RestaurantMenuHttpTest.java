package dev.techlabs.staffplatform.identity.data;
import com.google.gson.*;
import dev.techlabs.staffplatform.shared.network.*;
import dev.techlabs.staffplatform.shared.security.CredentialStore;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import org.junit.*;
import static org.junit.Assert.*;
public class RestaurantMenuHttpTest{
  MockWebServer server;HttpAuthBackend backend;
  static final String ID="10000000-0000-0000-0000-000000000001",PATH="api/staff/menu/items/"+ID+"/image";
  @Before public void setup()throws Exception{
    server=new MockWebServer();server.start();
    CredentialStore storage=new CredentialStore(){public String read(){return "";}public void replace(String s){}public void clear(){}};
    SessionCookieJar jar=new SessionCookieJar(storage,server.url("/"));
    Retrofit r=new Retrofit.Builder().baseUrl(server.url("/")).client(new OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false).build()).addConverterFactory(GsonConverterFactory.create()).build();
    backend=new HttpAuthBackend(r.create(IdentityApi.class),jar,new FakeAuthBackend.Flags(),r.create(ProtectedApi.class));
  }
  @After public void cleanup()throws Exception{server.shutdown();}
  MockResponse csrf(){return new MockResponse().setBody("{\"headerName\":\"X-CSRF-TOKEN\",\"token\":\"fixture\"}").addHeader("Set-Cookie","JSESSIONID=fixture; Path=/; HttpOnly");}
  Map<String,String> fields(){return Map.of("version","4","alt","Fixture","focusX","50","focusY","50","zoom","1","rotation","0");}
  private JsonElement catalogRead(String endpoint)throws Exception{
    return endpoint.endsWith("/items")
        ?backend.protectedJson(endpoint,"api/staff/menu/csrf","Bearer fixture",null,()->true)
        :backend.protectedArray(endpoint,"Bearer fixture",()->true);
  }
  @Test public void eachCatalogEndpointAcceptsItsActualControllerContract()throws Exception{
    dev.techlabs.staffplatform.features.restaurantmenu.FakeMenuRepository f=new dev.techlabs.staffplatform.features.restaurantmenu.FakeMenuRepository();
    for(String endpoint:Arrays.asList("api/staff/menu/items","api/staff/menu/collections","api/staff/menu/option-groups")){
      JsonElement expected=endpoint.endsWith("/items")?f.menu:endpoint.endsWith("/collections")?f.collections:f.groups;
      server.enqueue(new MockResponse().setBody(expected.toString()));assertEquals(expected,catalogRead(endpoint));
      RecordedRequest read=server.takeRequest();assertEquals("/"+endpoint,read.getPath());assertEquals("Bearer fixture",read.getHeader("Authorization"));
    }
  }
  @Test public void eachCatalogEndpointEnforcesItsDeclaredRootType()throws Exception{
    for(String endpoint:Arrays.asList("api/staff/menu/items","api/staff/menu/collections","api/staff/menu/option-groups")){
      server.enqueue(new MockResponse().setBody(endpoint.endsWith("/items")?"[]":"{}"));
      MenuReadDiagnostics.Failure error=assertThrows(MenuReadDiagnostics.Failure.class,()->catalogRead(endpoint));
      assertEquals(endpoint,error.endpoint);assertEquals(200,error.status);assertEquals("$",error.location);
      assertEquals("/"+endpoint,server.takeRequest().getPath());
    }
  }
  @Test public void eachCatalogEndpointReportsHttpStatusWithoutErrorBodySecrets()throws Exception{
    for(String endpoint:Arrays.asList("api/staff/menu/items","api/staff/menu/collections","api/staff/menu/option-groups")){
      server.enqueue(new MockResponse().setResponseCode(503).setBody("{\"message\":\"fixture-private-token-do-not-log\"}"));
      MenuReadDiagnostics.Failure error=assertThrows(MenuReadDiagnostics.Failure.class,()->catalogRead(endpoint));
      assertEquals(endpoint,error.endpoint);assertEquals(503,error.status);
      assertTrue(error.getMessage().contains("HTTP 503"));assertFalse(error.getMessage().contains("fixture-private-token-do-not-log"));
    }
  }
  @Test public void eachCatalogEndpointReportsMalformedJsonWithoutBodyLeak()throws Exception{
    for(String endpoint:Arrays.asList("api/staff/menu/items","api/staff/menu/collections","api/staff/menu/option-groups")){
      server.enqueue(new MockResponse().setBody("{\"private\":\"fixture-secret\",]"));
      MenuReadDiagnostics.Failure error=assertThrows(MenuReadDiagnostics.Failure.class,()->catalogRead(endpoint));
      assertEquals(200,error.status);assertTrue(error.getMessage().contains("Malformed JSON"));assertFalse(error.getMessage().contains("fixture-secret"));
    }
  }
  @Test public void authFailuresRetainApiFailureForExistingSessionRevocation()throws Exception{
    for(int status:new int[]{401,403}){
      server.enqueue(new MockResponse().setResponseCode(status));
      ApiFailure error=assertThrows(ApiFailure.class,()->catalogRead("api/staff/menu/option-groups"));
      assertEquals(status,error.status);
    }
  }
  @Test public void validItemResponsePreservesNullDescriptionAndAuthHeaders()throws Exception{
    dev.techlabs.staffplatform.features.restaurantmenu.FakeMenuRepository f=new dev.techlabs.staffplatform.features.restaurantmenu.FakeMenuRepository();
    f.menu.getAsJsonArray("items").get(0).getAsJsonObject().add("description",JsonNull.INSTANCE);
    server.enqueue(new MockResponse().setBody(f.menu.toString()));
    assertTrue(catalogRead("api/staff/menu/items").getAsJsonObject().getAsJsonArray("items").get(0).getAsJsonObject().get("description").isJsonNull());
    RecordedRequest read=server.takeRequest();assertEquals("Bearer fixture",read.getHeader("Authorization"));assertEquals("GET",read.getMethod());
  }
  @Test public void diagnosticLineHasOnlySafeMetadata(){
    String line=MenuReadDiagnostics.line("api/staff/menu/items",200,"JsonParseException","Malformed JSON","$.items[0].description");
    assertTrue(line.contains("method=GET"));assertTrue(line.contains("status=200"));assertTrue(line.contains("$.items[0].description"));
    assertFalse(line.contains("Bearer"));assertFalse(line.contains("Cookie"));assertFalse(line.contains("CSRF"));
  }
  @Test public void arraysUseSameBearerClientAndDecodeArray()throws Exception{
    server.enqueue(new MockResponse().setBody("[]"));assertEquals(0,backend.protectedArray("api/staff/menu/collections","Bearer fixture",()->true).size());
    RecordedRequest r=server.takeRequest();assertEquals("/api/staff/menu/collections",r.getPath());assertEquals("Bearer fixture",r.getHeader("Authorization"));
  }
  @Test public void optionAssignmentsUseExistingNestedEndpoint()throws Exception{
    server.enqueue(new MockResponse().setBody("[]"));backend.protectedArray("api/staff/menu/items/"+ID+"/option-groups","Bearer fixture",()->true);
    assertEquals("/api/staff/menu/items/"+ID+"/option-groups",server.takeRequest().getPath());
  }
  @Test public void multipartUsesCsrfCookiesVersionAndOptionalFile()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setResponseCode(204));
    backend.protectedUpload(PATH,"api/staff/menu/csrf","Bearer fixture",fields(),new byte[]{1,2,3},"image/png",()->true);
    assertEquals("/api/staff/menu/csrf",server.takeRequest().getPath());RecordedRequest r=server.takeRequest();
    assertEquals("/"+PATH,r.getPath());assertEquals("fixture",r.getHeader("X-CSRF-TOKEN"));assertTrue(r.getHeader("Cookie").contains("JSESSIONID=fixture"));
    String body=r.getBody().readUtf8();assertTrue(body.contains("name=\"file\""));assertTrue(body.contains("image/png"));assertTrue(body.contains("name=\"version\""));assertTrue(body.contains("name=\"rotation\""));
  }
  @Test public void metadataOnlyUploadDoesNotInventFilePart()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setResponseCode(204));
    backend.protectedUpload(PATH,"api/staff/menu/csrf","Bearer fixture",fields(),null,null,()->true);
    server.takeRequest();assertFalse(server.takeRequest().getBody().readUtf8().contains("name=\"file\""));
  }
  @Test public void revokedBeforeUploadProducesNoIo(){assertThrows(java.io.IOException.class,()->backend.protectedUpload(PATH,"api/staff/menu/csrf","Bearer fixture",fields(),new byte[]{1},"image/png",()->false));assertEquals(0,server.getRequestCount());}
  @Test public void revokedAfterCsrfNeverUploads()throws Exception{
    server.enqueue(csrf());AtomicInteger count=new AtomicInteger();
    assertThrows(java.io.IOException.class,()->backend.protectedUpload(PATH,"api/staff/menu/csrf","Bearer fixture",fields(),new byte[]{1},"image/png",()->count.incrementAndGet()==1));assertEquals(1,server.getRequestCount());
  }
  @Test public void invalidMimeOversizeAndForeignPathProduceNoIo(){
    assertThrows(java.io.IOException.class,()->backend.protectedUpload(PATH,"api/staff/menu/csrf","Bearer fixture",fields(),new byte[]{1},"image/gif",()->true));
    assertThrows(java.io.IOException.class,()->backend.protectedUpload(PATH,"api/staff/menu/csrf","Bearer fixture",fields(),new byte[8*1024*1024+1],"image/png",()->true));
    assertThrows(java.io.IOException.class,()->backend.protectedUpload("https://example.test/upload","api/staff/menu/csrf","Bearer fixture",fields(),null,null,()->true));assertEquals(0,server.getRequestCount());
  }
  @Test public void uncertainUploadIsNotReplayed()throws Exception{
    server.enqueue(csrf());server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
    assertThrows(java.io.IOException.class,()->backend.protectedUpload(PATH,"api/staff/menu/csrf","Bearer fixture",fields(),new byte[]{1},"image/png",()->true));assertEquals(2,server.getRequestCount());
  }
  @Test public void mediaReadUsesBackendRelativePathWithoutBearer()throws Exception{
    server.enqueue(new MockResponse().setBody(new okio.Buffer().write(new byte[]{1,2,3})));assertArrayEquals(new byte[]{1,2,3},backend.menuMedia("media/menu/"+ID+".jpg",()->true));
    RecordedRequest r=server.takeRequest();assertNull(r.getHeader("Authorization"));assertEquals("/media/menu/"+ID+".jpg",r.getPath());
  }
  @Test public void externalMediaAndTraversalAreRejectedWithoutIo(){
    assertThrows(java.io.IOException.class,()->backend.menuMedia("https://foreign.test/media/menu/"+ID+".jpg",()->true));
    assertThrows(java.io.IOException.class,()->backend.menuMedia("media/menu/../secret",()->true));assertEquals(0,server.getRequestCount());
  }
}
