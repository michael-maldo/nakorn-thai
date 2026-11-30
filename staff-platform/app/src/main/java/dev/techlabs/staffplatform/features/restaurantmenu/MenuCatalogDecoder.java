package dev.techlabs.staffplatform.features.restaurantmenu;

import com.google.gson.*;
import java.math.*;
import java.util.*;

/** Read DTO validation is deliberately independent of stricter create/update form rules. */
final class MenuCatalogDecoder {
  private static final String BASE=RestaurantMenuApi.PATH;
  static void items(JsonObject menu) {
    String endpoint=BASE+"/items";
    JsonObject root=object(menu,endpoint,"$");
    JsonArray items=list(root,"items",endpoint,"$");
    for(int i=0;i<items.size();i++){
      String p="$.items["+i+"]";JsonObject row=object(items.get(i),endpoint,p);
      uuid(row,"id",endpoint,p);string(row,"name",endpoint,p);string(row,"slug",endpoint,p);
      optionalString(row,"description",endpoint,p); // V20 explicitly permits NULL descriptions.
      uuid(row,"categoryId",endpoint,p);string(row,"status",endpoint,p);bool(row,"available",endpoint,p);
      number(row,"displayOrder",endpoint,p);number(row,"version",endpoint,p);
      JsonArray ids=list(row,"collectionIds",endpoint,p);
      for(int n=0;n<ids.size();n++)uuidValue(ids.get(n),endpoint,p+".collectionIds["+n+"]");
      JsonArray prices=list(row,"prices",endpoint,p);
      for(int n=0;n<prices.size();n++){
        String pricePath=p+".prices["+n+"]";JsonObject price=object(prices.get(n),endpoint,pricePath);
        uuid(price,"id",endpoint,pricePath);string(price,"name",endpoint,pricePath);
        JsonElement amount=price.get("amount");
        try {
          if(amount==null||!amount.isJsonPrimitive()||!amount.getAsJsonPrimitive().isNumber())throw new ArithmeticException();
          BigDecimal value=amount.getAsBigDecimal();
          if(value.signum()<0)throw new ArithmeticException();
          value.setScale(2,RoundingMode.UNNECESSARY).movePointRight(2).longValueExact();
        } catch(RuntimeException invalid){throw error(endpoint,pricePath+".amount","non-negative AUD amount in whole cents");}
      }
    }
    for(String key:Arrays.asList("categories","collections")){
      JsonArray options=list(root,key,endpoint,"$");
      for(int i=0;i<options.size();i++){
        String p="$."+key+"["+i+"]";JsonObject row=object(options.get(i),endpoint,p);
        uuid(row,"id",endpoint,p);string(row,"name",endpoint,p);
      }
    }
  }
  static void collections(JsonArray rows){
    String endpoint=BASE+"/collections";if(rows==null)throw error(endpoint,"$","array");
    for(int i=0;i<rows.size();i++){
      String p="$["+i+"]";JsonObject row=object(rows.get(i),endpoint,p);
      JsonObject collection=resource(row.get("collection"),endpoint,p+".collection");
      for(String key:Arrays.asList("name","slug","status","timezone"))string(collection,key,endpoint,p+".collection.data");
      optionalString(collection,"description",endpoint,p+".collection.data");
      bool(collection,"active",endpoint,p+".collection.data");number(collection,"displayOrder",endpoint,p+".collection.data");
      for(String key:Arrays.asList("schedules","categories","memberships")){
        JsonArray children=list(row,key,endpoint,p);
        for(int n=0;n<children.size();n++)resource(children.get(n),endpoint,p+"."+key+"["+n+"]");
      }
      availability(row,"orderingAvailability",endpoint,p);
      string(row,"restaurantTimezone",endpoint,p);
    }
  }
  static void groups(JsonArray rows){
    String endpoint=BASE+"/option-groups";if(rows==null)throw error(endpoint,"$","array");
    for(int i=0;i<rows.size();i++){
      String p="$["+i+"]";JsonObject row=object(rows.get(i),endpoint,p);
      JsonObject group=resource(row.get("group"),endpoint,p+".group");
      for(String key:Arrays.asList("name","code","selectionType"))string(group,key,endpoint,p+".group.data");
      bool(group,"active",endpoint,p+".group.data");
      JsonArray options=list(row,"options",endpoint,p);
      for(int n=0;n<options.size();n++){
        String path=p+".options["+n+"]";JsonObject data=resource(options.get(n),endpoint,path);
        string(data,"name",endpoint,path+".data");string(data,"code",endpoint,path+".data");
        bool(data,"active",endpoint,path+".data");number(data,"displayOrder",endpoint,path+".data");
      }
    }
  }
  private static void availability(JsonObject row,String key,String e,String p){
    JsonObject data=object(row.get(key),e,p+"."+key);bool(data,"available",e,p+"."+key);string(data,"reason",e,p+"."+key);
  }
  private static JsonObject resource(JsonElement element,String e,String p){
    JsonObject row=object(element,e,p);uuid(row,"id",e,p);number(row,"version",e,p);return object(row.get("data"),e,p+".data");
  }
  private static JsonObject object(JsonElement value,String e,String p){
    if(value==null||!value.isJsonObject())throw error(e,p,"object");return value.getAsJsonObject();
  }
  private static JsonArray list(JsonObject row,String key,String e,String p){
    if(!row.has(key)||!row.get(key).isJsonArray())throw error(e,p+"."+key,"array");return row.getAsJsonArray(key);
  }
  private static void string(JsonObject row,String key,String e,String p){
    JsonElement value=row.get(key);
    if(value==null||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isString())throw error(e,p+"."+key,"string");
  }
  private static void optionalString(JsonObject row,String key,String e,String p){
    if(row.has(key)&&!row.get(key).isJsonNull())string(row,key,e,p);
  }
  private static void bool(JsonObject row,String key,String e,String p){
    JsonElement value=row.get(key);
    if(value==null||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isBoolean())throw error(e,p+"."+key,"boolean");
  }
  private static void number(JsonObject row,String key,String e,String p){
    JsonElement value=row.get(key);
    try{
      if(value==null||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isNumber()||value.getAsBigDecimal().longValueExact()<0)throw new ArithmeticException();
    }catch(RuntimeException invalid){throw error(e,p+"."+key,"non-negative integer");}
  }
  private static void uuid(JsonObject row,String key,String e,String p){uuidValue(row.get(key),e,p+"."+key);}
  private static void uuidValue(JsonElement value,String e,String p){
    try{if(value==null||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isString())throw new IllegalArgumentException();UUID.fromString(value.getAsString());}
    catch(RuntimeException invalid){throw error(e,p,"UUID");}
  }
  private static MenuResponseException error(String e,String p,String expected){return new MenuResponseException(e,p,expected);}
  private MenuCatalogDecoder(){}
}
