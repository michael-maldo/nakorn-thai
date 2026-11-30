package dev.techlabs.staffplatform.auth;
import com.google.gson.*;
import dev.techlabs.staffplatform.features.restaurantscheduling.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** Instrumentation-only in-memory server. No scheduling HTTP is possible from UI tests. */
public final class FakeRestaurantSchedulingRepository implements RestaurantSchedulingRepository {
  public static final String WINDOW="00000000-0000-0000-0000-000000000001";
  public static final String CLOSURE="00000000-0000-0000-0000-000000000002";
  private final SessionManager sessions;
  private final JsonObject data;
  public int writes, reads;public String lastMethod,lastPath;public JsonObject lastBody;
  public boolean failLoad,failSave;private int sequence=10;
  public FakeRestaurantSchedulingRepository(SessionManager sessions){
    this.sessions=sessions;
    data=JsonParser.parseString("{\"settings\":{\"timezone\":\"Australia/Melbourne\",\"version\":3},"
        + "\"hours\":[{\"id\":\""+WINDOW+"\",\"dayOfWeek\":1,\"opensAt\":\"09:00:07\",\"closesAt\":\"00:00:03\",\"active\":true,\"displayOrder\":0,\"version\":4}],"
        + "\"closedDates\":[{\"id\":\""+CLOSURE+"\",\"closedDate\":\"2026-10-04\",\"reason\":\"Holiday\",\"version\":5}]}").getAsJsonObject();
  }
  public String sessionKey(){return sessions.adminSessionKey();}
  public AutoCloseable observeSession(Runnable r){return sessions.observe(r);}
  public CompletableFuture<RestaurantSchedulingApi.Snapshot> load(String key){
    reads++;return response(key,failLoad);
  }
  private CompletableFuture<RestaurantSchedulingApi.Snapshot> response(String key,boolean fail){
    CompletableFuture<RestaurantSchedulingApi.Snapshot> future=new CompletableFuture<>();
    try{
      if(key==null||!key.equals(sessionKey())||fail)throw new IOException("Fixture failure.");
      future.complete(RestaurantSchedulingApi.decode(data));
    }catch(IOException e){future.completeExceptionally(e);}return future;
  }
  public CompletableFuture<RestaurantSchedulingApi.Snapshot> mutate(String key,String method,String path,JsonObject body){
    if(key==null||!key.equals(sessionKey()))return response(key,true);
    writes++;lastMethod=method;lastPath=path;lastBody=body;
    if(failSave)return response(key,true);
    if(path.equals("/settings")){
      JsonObject settings=body.deepCopy();settings.addProperty("version",body.get("version").getAsLong()+1);data.add("settings",settings);
    }else{
      String category=path.startsWith("/hours")?"hours":"closedDates";
      JsonArray array=data.getAsJsonArray(category);
      String id=path.indexOf('/',1)>=0?path.substring(path.indexOf('/',1)+1).split("\\?")[0]:null;
      for(int i=array.size()-1;i>=0;i--)if(array.get(i).getAsJsonObject().get("id").getAsString().equals(id))array.remove(i);
      if(!method.equals("DELETE")){
        JsonObject row=body.deepCopy();row.addProperty("id",id==null?String.format(java.util.Locale.ROOT,"00000000-0000-0000-0000-%012d",sequence++):id);
        row.addProperty("version",body.has("version")?body.get("version").getAsLong()+1:0);array.add(row);
      }
    }
    return response(key,false);
  }
}
