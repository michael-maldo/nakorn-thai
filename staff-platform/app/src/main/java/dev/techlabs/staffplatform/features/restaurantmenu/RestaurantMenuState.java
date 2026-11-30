package dev.techlabs.staffplatform.features.restaurantmenu;
import com.google.gson.*;
public final class RestaurantMenuState {
  final RestaurantMenuRepository.Catalog catalog;
  public final boolean busy,authorized,dirty,needsReload;
  public final int tab, formRevision;
  public final String section, membershipQuery;
  public final java.util.Map<String,String> errors;
  public final String query,status,itemId,collectionId,kind,message,imageUri;
  final JsonObject draft;
  final JsonArray assignments;
  RestaurantMenuState(RestaurantMenuRepository.Catalog catalog,boolean busy,boolean authorized,boolean dirty,
      boolean needsReload,int tab,int formRevision,String query,String status,String itemId,String collectionId,
      String kind,String message,JsonObject draft,JsonArray assignments,String imageUri,
      String section,String membershipQuery,java.util.Map<String,String> errors){
    this.section=section;this.membershipQuery=membershipQuery;
    this.errors=java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(errors));
    this.catalog=catalog;this.busy=busy;this.authorized=authorized;this.dirty=dirty;this.needsReload=needsReload;
    this.tab=tab;this.formRevision=formRevision;this.query=query;this.status=status;this.itemId=itemId;
    this.collectionId=collectionId;this.kind=kind;this.message=message;
    this.draft=draft==null?null:draft.deepCopy();this.assignments=assignments.deepCopy();this.imageUri=imageUri;
  }
  public boolean canCreate(){
    return authorized&&!busy&&!needsReload&&catalog!=null
        &&(tab==1||!RestaurantMenuApi.array(catalog.menu,"categories").isEmpty());
  }
  public JsonArray visible(){return catalog==null?new JsonArray():RestaurantMenuApi.filtered(catalog.menu,catalog.collections,tab,query,status);}
}
