package dev.techlabs.staffplatform.features.homepage;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;

/** Strict mapping of the backend's existing versioned homepage DTO. */
public final class HomePageApi {
  public static final String PATH="api/staff/menu/homepage", CSRF="api/staff/menu/csrf";
  public static final class Choice {
    public final String id,name,status;
    Choice(String id,String name,String status){this.id=id;this.name=name;this.status=status;}
  }
  public static final class Snapshot {
    public final long version;
    public final List<String> ids;
    public final List<Choice> choices;
    Snapshot(long version,List<String> ids,List<Choice> choices){
      this.version=version;this.ids=Collections.unmodifiableList(new ArrayList<>(ids));
      this.choices=Collections.unmodifiableList(new ArrayList<>(choices));
    }
  }
  private static String string(JsonObject row,String key){
    JsonElement e=row.get(key);
    if(e==null||!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isString())throw new IllegalArgumentException();
    return e.getAsString();
  }
  private static String uuid(String value){
    String canonical=UUID.fromString(value).toString();
    if(!canonical.equalsIgnoreCase(value))throw new IllegalArgumentException();
    return canonical;
  }
  public static Snapshot decode(JsonObject response)throws IOException{
    try{
      JsonElement version=response.get("version");
      if(version==null||!version.isJsonPrimitive()||!version.getAsJsonPrimitive().isNumber()
          ||!version.getAsString().matches("0|[1-9][0-9]*"))throw new IllegalArgumentException();
      long number=Long.parseLong(version.getAsString());
      JsonArray ids=response.getAsJsonArray("collectionIds"),choices=response.getAsJsonArray("collections");
      if(ids==null||choices==null||ids.size()>20)throw new IllegalArgumentException();
      List<String> selected=new ArrayList<>();Set<String> seen=new HashSet<>();
      for(JsonElement entry:ids){
        if(!entry.isJsonPrimitive()||!entry.getAsJsonPrimitive().isString())throw new IllegalArgumentException();
        String id=uuid(entry.getAsString());if(!seen.add(id))throw new IllegalArgumentException();selected.add(id);
      }
      List<Choice> available=new ArrayList<>();seen.clear();
      for(JsonElement entry:choices){
        JsonObject row=entry.getAsJsonObject();String id=uuid(string(row,"id"));
        String name=string(row,"name"),status=string(row,"status");
        if(!seen.add(id)||name.trim().isEmpty()||status.trim().isEmpty())throw new IllegalArgumentException();
        available.add(new Choice(id,name,status));
      }
      return new Snapshot(number,selected,available);
    }catch(RuntimeException invalid){throw new IOException("Home page settings response is invalid. Refresh or contact an administrator.",invalid);}
  }
  public static JsonObject update(Snapshot baseline,List<String> ids){
    if(baseline==null||ids.size()>20||new HashSet<>(ids).size()!=ids.size())throw new IllegalArgumentException("Select each collection once, up to 20.");
    JsonObject body=new JsonObject();body.addProperty("version",baseline.version);JsonArray selected=new JsonArray();
    for(String id:ids)selected.add(uuid(id));body.add("collectionIds",selected);return body;
  }
  private HomePageApi(){}
}
