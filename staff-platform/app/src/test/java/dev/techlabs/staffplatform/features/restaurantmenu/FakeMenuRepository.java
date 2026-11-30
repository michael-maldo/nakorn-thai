package dev.techlabs.staffplatform.features.restaurantmenu;
import com.google.gson.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.util.*;
import java.util.concurrent.*;
public class FakeMenuRepository implements RestaurantMenuRepository {
  public static final String ITEM="10000000-0000-0000-0000-000000000001",CATEGORY="20000000-0000-0000-0000-000000000001",
      COLLECTION="30000000-0000-0000-0000-000000000001",GROUP="40000000-0000-0000-0000-000000000001",
      OPTION="50000000-0000-0000-0000-000000000001",PRICE="60000000-0000-0000-0000-000000000001";
  public String key="admin",method,path;public JsonObject body;
  public int reads,writes,uploads,imageReads;public boolean failLoad,failWrite;
  public Throwable failure;public CompletableFuture<Catalog> pendingLoad;public CompletableFuture<JsonObject> pendingWrite;
  private Runnable listener=()->{};private final SessionManager sessions;
  public final JsonObject menu;public final JsonArray collections,groups,assigned;
  public FakeMenuRepository(){this(null);}
  public FakeMenuRepository(SessionManager sessions){
    this.sessions=sessions;
    menu=JsonParser.parseString("{\"items\":[{\"id\":\""+ITEM+"\",\"name\":\"Fixture curry\",\"slug\":\"fixture-curry\",\"description\":\"Fixture description\",\"categoryId\":\""+CATEGORY+"\",\"status\":\"PUBLISHED\",\"available\":true,\"displayOrder\":0,\"collectionIds\":[\""+COLLECTION+"\"],\"version\":4,\"image\":null,\"prices\":[{\"id\":\""+PRICE+"\",\"name\":\"Standard\",\"amount\":15.90}]}],\"categories\":[{\"id\":\""+CATEGORY+"\",\"name\":\"Curries\"}],\"collections\":[{\"id\":\""+COLLECTION+"\",\"name\":\"Fixture dinner\"}]}").getAsJsonObject();
    collections=JsonParser.parseString("[{\"collection\":{\"id\":\""+COLLECTION+"\",\"version\":2,\"data\":{\"name\":\"Fixture dinner\",\"slug\":\"fixture-dinner\",\"status\":\"PUBLISHED\",\"active\":true,\"displayOrder\":0,\"timezone\":\"Australia/Melbourne\",\"startsAt\":null,\"endsAt\":null,\"dailyCutoffTime\":null}},\"schedules\":[],\"categories\":[],\"memberships\":[],\"orderingAvailability\":{\"available\":true,\"reason\":\"AVAILABLE\"},\"availability\":{\"available\":true,\"reason\":\"AVAILABLE\"},\"restaurantTimezone\":\"Australia/Melbourne\",\"restaurantOpen\":true}]").getAsJsonArray();
    groups=JsonParser.parseString("[{\"group\":{\"id\":\""+GROUP+"\",\"version\":3,\"data\":{\"name\":\"Fixture protein\",\"code\":\"fixture-protein\",\"selectionType\":\"SINGLE\",\"active\":true}},\"options\":[{\"id\":\""+OPTION+"\",\"version\":1,\"data\":{\"name\":\"Fixture choice\",\"code\":\"fixture-choice\",\"active\":true,\"displayOrder\":0}}]}]").getAsJsonArray();
    assigned=JsonParser.parseString("[{\"id\":\""+GROUP+"\",\"version\":1,\"data\":{\"minSelections\":1,\"maxSelections\":1,\"displayOrder\":0,\"groupVersion\":3,\"prices\":[{\"optionId\":\""+OPTION+"\",\"priceDeltaMinor\":250}]}}]").getAsJsonArray();
  }
  public String sessionKey(){return sessions==null?key:sessions.adminSessionKey();}
  public AutoCloseable observeSession(Runnable r){listener=r;return sessions==null?()->{}:sessions.observe(r);}
  public void revoke(){key=null;listener.run();}
  private <T>CompletableFuture<T> failed(Throwable error){CompletableFuture<T> f=new CompletableFuture<>();f.completeExceptionally(error);return f;}
  public Catalog catalog(){return new Catalog(menu,collections,groups);}
  public CompletableFuture<Catalog> load(String key){
    if(key==null||!key.equals(sessionKey()))return failed(new java.io.IOException("Denied"));reads++;
    if(pendingLoad!=null)return pendingLoad;if(failLoad)return failed(new java.io.IOException("offline"));return CompletableFuture.completedFuture(catalog());
  }
  public CompletableFuture<JsonArray> assignments(String key,String item){return CompletableFuture.completedFuture(assigned.deepCopy());}
  public CompletableFuture<JsonObject> mutate(String key,String method,String path,JsonObject body){
    if(key==null||!key.equals(sessionKey()))return failed(new java.io.IOException("Denied"));
    writes++;this.method=method;this.path=path;this.body=body;
    if(pendingWrite!=null)return pendingWrite;
    if(failWrite||failure!=null)return failed(failure==null?new java.io.IOException("offline"):failure);
    JsonObject result=new JsonObject();
    if(path.startsWith("/items")&&!path.contains("option-groups")){
      JsonArray items=menu.getAsJsonArray("items");JsonObject current=RestaurantMenuApi.find(items,ITEM);
      if(method.equals("DELETE"))current.addProperty("status","ARCHIVED");
      else if(method.equals("PUT")){JsonObject changed=body.deepCopy();changed.addProperty("id",ITEM);changed.addProperty("version",5);changed.add("image",JsonNull.INSTANCE);
        for(JsonElement p:changed.getAsJsonArray("prices"))p.getAsJsonObject().addProperty("name","Standard");
        items.set(0,changed);}
      else{String id="10000000-0000-0000-0000-000000000099";JsonObject row=body.deepCopy();row.addProperty("id",id);row.addProperty("version",0);row.add("image",JsonNull.INSTANCE);items.add(row);result.addProperty("id",id);}
    }else if(path.equals("/collections")||path.equals("/collections/"+COLLECTION)){
      if(method.equals("POST")){
        String id="30000000-0000-0000-0000-000000000099";JsonObject row=collections.get(0).getAsJsonObject().deepCopy();
        row.getAsJsonObject("collection").addProperty("id",id);row.getAsJsonObject("collection").add("data",body.deepCopy());collections.add(row);result.addProperty("id",id);
      }else if(method.equals("PUT"))collections.get(0).getAsJsonObject().getAsJsonObject("collection").add("data",body.deepCopy());
      else collections.get(0).getAsJsonObject().getAsJsonObject("collection").getAsJsonObject("data").addProperty("status","ARCHIVED");
    }
    return CompletableFuture.completedFuture(result);
  }
  public CompletableFuture<Void> upload(String key,String item,Map<String,String> fields,byte[] bytes,String mime){
    if(key==null||!key.equals(sessionKey()))return failed(new java.io.IOException("Denied"));uploads++;
    if(failWrite)return failed(new java.io.IOException("offline"));return CompletableFuture.completedFuture(null);
  }
  public CompletableFuture<byte[]> image(String key,String path){imageReads++;return failed(new java.io.IOException("fixture has no image"));}
}
