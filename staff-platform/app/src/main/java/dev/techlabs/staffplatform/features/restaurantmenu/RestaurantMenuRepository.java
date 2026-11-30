package dev.techlabs.staffplatform.features.restaurantmenu;
import com.google.gson.*;
import dev.techlabs.staffplatform.identity.data.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** All I/O uses the existing serialized, ADMIN/session-bound transport. */
public interface RestaurantMenuRepository {
  final class Catalog {
    final JsonObject menu;
    final JsonArray collections,groups;
    final String optionsError;
    public boolean optionsAvailable(){return groups!=null;}
    public String optionsError(){return optionsError;}
    public Catalog(JsonObject menu,JsonArray collections,JsonArray groups){
      this(menu,collections,groups,null);
    }
    public Catalog(JsonObject menu,JsonArray collections,JsonArray groups,String optionsError){
      MenuCatalogDecoder.items(menu);
      MenuCatalogDecoder.collections(collections);
      if(groups!=null||optionsError==null)MenuCatalogDecoder.groups(groups);
      this.menu=menu.deepCopy();this.collections=collections.deepCopy();
      this.groups=groups==null?null:groups.deepCopy();this.optionsError=optionsError;
    }
  }
  String sessionKey();
  AutoCloseable observeSession(Runnable listener);
  CompletableFuture<Catalog> load(String key);
  CompletableFuture<JsonArray> assignments(String key,String item);
  CompletableFuture<JsonObject> mutate(String key,String method,String path,JsonObject body);
  CompletableFuture<Void> upload(String key,String item,Map<String,String> fields,byte[] bytes,String mime);
  CompletableFuture<byte[]> image(String key,String path);
  final class Backend implements RestaurantMenuRepository {
    private final SessionManager sessions;
    public Backend(SessionManager sessions){this.sessions=sessions;}
    public String sessionKey(){return sessions.adminSessionKey();}
    public AutoCloseable observeSession(Runnable r){return sessions.observe(r);}
    private BooleanSupplier guard(String key){return ()->key!=null&&key.equals(sessions.adminSessionKey());}
    public CompletableFuture<Catalog> load(String key){
      return sessions.authorized(key,(api,bearer)->{
        BooleanSupplier allowed=guard(key);
        JsonObject menu=api.protectedJson(RestaurantMenuApi.PATH+"/items",RestaurantMenuApi.CSRF,bearer,null,allowed);
        JsonArray collections=api.protectedArray(RestaurantMenuApi.PATH+"/collections",bearer,allowed);
        // These two resources are required by item saves, including collection membership.
        MenuCatalogDecoder.items(menu);
        MenuCatalogDecoder.collections(collections);
        JsonArray groups;
        try {
          groups=api.protectedArray(RestaurantMenuApi.PATH+"/option-groups",bearer,allowed);
          MenuCatalogDecoder.groups(groups);
        } catch(ApiFailure denied) {
          // Never downgrade authentication/authorization failure to partial success.
          if(denied.status==401||denied.status==403)throw denied;
          return new Catalog(menu,collections,null,"Options & extras unavailable (HTTP "+denied.status+"). Refresh before editing options.");
        } catch(dev.techlabs.staffplatform.shared.network.MenuReadDiagnostics.Failure|MenuResponseException unavailable) {
          return new Catalog(menu,collections,null,"Options & extras unavailable. "+unavailable.getMessage()+" Refresh before editing options.");
        } catch(java.io.IOException unavailable) {
          dev.techlabs.staffplatform.shared.network.MenuReadDiagnostics.record(
              RestaurantMenuApi.PATH+"/option-groups",0,unavailable.getClass().getSimpleName(),"Options read failed","");
          return new Catalog(menu,collections,null,"Options & extras unavailable. GET /api/staff/menu/option-groups could not be completed. Check connectivity and refresh.");
        }
        return new Catalog(menu,collections,groups);
      });
    }
    public CompletableFuture<JsonArray> assignments(String key,String item){
      return sessions.authorized(key,(api,bearer)->api.protectedArray(RestaurantMenuApi.PATH+"/items/"+RestaurantMenuApi.uuid(item)+"/option-groups",bearer,guard(key)));
    }
    public CompletableFuture<JsonObject> mutate(String key,String method,String path,JsonObject body){
      return sessions.authorized(key,(api,bearer)->{
        if(!path.matches("/(items|collections|option-groups)(/[a-f0-9-]{36})?(/(schedules|categories|items|options|option-groups)(/[a-f0-9-]{36})?)?(\\?version=[0-9]+)?"))
          throw new IllegalArgumentException("Invalid menu path.");
        BooleanSupplier allowed=guard(key);String url=RestaurantMenuApi.PATH+path;
        switch(method){
          case "POST":return api.protectedPost(url,RestaurantMenuApi.CSRF,bearer,body,allowed);
          case "PUT":return api.protectedJson(url,RestaurantMenuApi.CSRF,bearer,body,allowed);
          case "DELETE":api.protectedDelete(url,RestaurantMenuApi.CSRF,bearer,allowed);return new JsonObject();
          default:throw new IllegalArgumentException("Unsupported menu operation.");
        }
      });
    }
    public CompletableFuture<Void> upload(String key,String item,Map<String,String> fields,byte[] bytes,String mime){
      return sessions.authorized(key,(api,bearer)->{
        api.protectedUpload(RestaurantMenuApi.PATH+"/items/"+RestaurantMenuApi.uuid(item)+"/image",
            RestaurantMenuApi.CSRF,bearer,fields,bytes,mime,guard(key));return null;
      });
    }
    public CompletableFuture<byte[]> image(String key,String path){
      return sessions.authorized(key,(api,bearer)->api.menuMedia(path.startsWith("/")?path.substring(1):path,guard(key)));
    }
  }
}
