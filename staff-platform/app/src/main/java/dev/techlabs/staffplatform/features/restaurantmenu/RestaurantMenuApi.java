package dev.techlabs.staffplatform.features.restaurantmenu;

import com.google.gson.*;
import java.math.*;
import java.time.*;
import java.util.*;

/** Exact existing DTO mapping. Currency is decimal AUD or integer cents, never binary floating point. */
public final class RestaurantMenuApi {
  public static final String PATH="api/staff/menu", CSRF=PATH+"/csrf";
  public static final List<String> STATUSES=Collections.unmodifiableList(Arrays.asList("DRAFT","PUBLISHED","ARCHIVED"));
  public static String value(JsonObject object,String key){return object!=null&&object.has(key)&&!object.get(key).isJsonNull()?object.get(key).getAsString():"";}
  public static JsonArray array(JsonObject object,String key){return object.has(key)&&object.get(key).isJsonArray()?object.getAsJsonArray(key):new JsonArray();}
  public static JsonObject find(JsonArray rows,String id){
    for(JsonElement e:rows)if(value(e.getAsJsonObject(),"id").equals(id))return e.getAsJsonObject();return null;
  }
  public static String id(JsonObject row){return value(row,"id");}
  public static String uuid(String value){return UUID.fromString(value).toString();}
  public static String name(JsonArray options,String id){JsonObject row=find(options,id);return row==null?"—":value(row,"name");}
  public static BigDecimal money(String value){
    try{
      BigDecimal amount=new BigDecimal(value);
      if(amount.signum()<0||amount.compareTo(new BigDecimal("9999999.99"))>0)throw new IllegalArgumentException();
      return amount.setScale(2,RoundingMode.UNNECESSARY);
    }catch(RuntimeException failure){throw new IllegalArgumentException("Enter an AUD amount from 0.00 to 9999999.99 with at most two decimal places.");}
  }
  public static long minor(String value){return money(value).movePointRight(2).longValueExact();}
  public static String dollars(JsonElement amount){return "$"+new BigDecimal(amount.getAsString()).setScale(2,RoundingMode.UNNECESSARY).toPlainString();}
  public static String cents(JsonElement amount){return "$"+new BigDecimal(amount.getAsString()).movePointLeft(2).setScale(2,RoundingMode.UNNECESSARY).toPlainString();}
  public static JsonArray filtered(JsonObject menu,JsonArray collections,int tab,String query,String status){
    JsonArray result=new JsonArray();String q=query.toLowerCase(Locale.ROOT);
    for(JsonElement element:tab==0?array(menu,"items"):collections){
      JsonObject raw=element.getAsJsonObject(), row=tab==0?raw:raw.getAsJsonObject("collection").getAsJsonObject("data");
      String itemStatus=value(row,"status");
      boolean visible=tab==1||status.equals("all")||(status.equals("current")?!itemStatus.equals("ARCHIVED"):status.equals(itemStatus));
      String text=value(row,"name")+" "+(tab==0?name(array(menu,"categories"),value(row,"categoryId")):value(row,"slug"));
      if(visible&&text.toLowerCase(Locale.ROOT).contains(q))result.add(raw.deepCopy());
    }return result;
  }
  public static JsonObject request(String kind,JsonObject draft){
    JsonObject body=new JsonObject();
    switch(kind){
      case "item":
        required(body,draft,"name",150);slug(body,draft,"slug",180);required(body,draft,"description",10000);
        body.addProperty("categoryId",uuid(value(draft,"categoryId")));status(body,draft);bool(body,draft,"available");order(body,draft);
        JsonArray ids=new JsonArray();for(JsonElement id:array(draft,"collectionIds"))ids.add(uuid(id.getAsString()));
        if(ids.size()>100)throw new IllegalArgumentException("Choose at most 100 collections.");body.add("collectionIds",ids);
        JsonArray prices=new JsonArray();Set<String> seen=new HashSet<>();
        for(JsonElement entry:array(draft,"prices")){
          JsonObject source=entry.getAsJsonObject(),price=new JsonObject();String id=value(source,"id");
          if(!id.isEmpty()){if(!seen.add(id))throw new IllegalArgumentException("Duplicate variation.");price.addProperty("id",uuid(id));}
          else price.add("id",JsonNull.INSTANCE);
          price.addProperty("amount",money(value(source,"amount")));prices.add(price);
        }body.add("prices",prices);break;
      case "collection":
        required(body,draft,"name",150);slug(body,draft,"slug",180);optional(body,draft,"description",10000);
        status(body,draft);bool(body,draft,"active");order(body,draft);
        String zone=value(draft,"timezone");ZoneId.of(zone);if(zone.length()>64)throw new IllegalArgumentException("Timezone is too long.");
        body.addProperty("timezone",zone);instant(body,draft,"startsAt");instant(body,draft,"endsAt");
        if(!value(body,"startsAt").isEmpty()&&!value(body,"endsAt").isEmpty()
            && !Instant.parse(value(body,"startsAt")).isBefore(Instant.parse(value(body,"endsAt"))))
          throw new IllegalArgumentException("Collection end must follow start.");
        time(body,draft,"dailyCutoffTime");break;
      case "schedule":
        String rule=value(draft,"ruleType");if(!Arrays.asList("WEEKLY","SPECIFIC_DATE").contains(rule))throw new IllegalArgumentException("Choose a rule type.");
        body.addProperty("ruleType",rule);
        if(rule.equals("WEEKLY")){integer(body,draft,"dayOfWeek",1,7);body.add("specificDate",JsonNull.INSTANCE);}
        else{body.add("dayOfWeek",JsonNull.INSTANCE);body.addProperty("specificDate",LocalDate.parse(value(draft,"specificDate")).toString());}
        time(body,draft,"startTime");time(body,draft,"endTime");
        if(value(body,"startTime").isEmpty()!=value(body,"endTime").isEmpty()
            ||!value(body,"startTime").isEmpty()&&LocalTime.parse(value(body,"startTime")).equals(LocalTime.parse(value(body,"endTime"))))
          throw new IllegalArgumentException("Use different start/end times, or leave both blank for all day.");
        bool(body,draft,"active");order(body,draft);break;
      case "placement":
        body.addProperty("categoryId",uuid(value(draft,"categoryId")));order(body,draft);break;
      case "membership":
        String placement=value(draft,"collectionCategoryId");
        if(placement.isEmpty())body.add("collectionCategoryId",JsonNull.INSTANCE);else body.addProperty("collectionCategoryId",uuid(placement));
        if(value(draft,"priceOverrideMinor").isEmpty())body.add("priceOverrideMinor",JsonNull.INSTANCE);
        else integer(body,draft,"priceOverrideMinor",0,Long.MAX_VALUE);
        order(body,draft);break;
      case "choice":
        required(body,draft,"name",100);slug(body,draft,"code",100);bool(body,draft,"active");order(body,draft);break;
      case "newGroup":
        required(body,draft,"name",100);slug(body,draft,"code",100);
        String selection=value(draft,"selectionType");
        if(!Arrays.asList("SINGLE","MULTIPLE").contains(selection))throw new IllegalArgumentException("Choose an option type.");
        body.addProperty("selectionType",selection);integer(body,draft,"maxSelections",1,100);order(body,draft);
        if(selection.equals("SINGLE")&&body.get("maxSelections").getAsInt()!=1)throw new IllegalArgumentException("Single choice must allow one selection.");
        JsonArray choices=new JsonArray();
        for(JsonElement e:array(draft,"options")){
          JsonObject choice=new JsonObject();required(choice,e.getAsJsonObject(),"name",100);slug(choice,e.getAsJsonObject(),"code",100);
          choice.addProperty("priceDeltaMinor",minor(value(e.getAsJsonObject(),"amount")));choices.add(choice);
        }
        if(choices.size()<1||choices.size()>100)throw new IllegalArgumentException("Use 1 to 100 choices.");body.add("options",choices);break;
      case "assignment":
        integer(body,draft,"minSelections",0,100);integer(body,draft,"maxSelections",1,100);order(body,draft);
        integer(body,draft,"groupVersion",0,Long.MAX_VALUE);
        if(body.get("minSelections").getAsInt()>body.get("maxSelections").getAsInt())throw new IllegalArgumentException("Maximum must be at least the minimum.");
        if(Boolean.parseBoolean(value(draft,"_single"))&&(body.get("maxSelections").getAsInt()!=1||body.get("minSelections").getAsInt()>1))throw new IllegalArgumentException("Single choice allows at most one selection.");
        JsonArray optionPrices=new JsonArray();
        for(JsonElement e:array(draft,"prices")){
          JsonObject source=e.getAsJsonObject();if(value(source,"amount").isEmpty())continue;
          JsonObject price=new JsonObject();price.addProperty("optionId",uuid(value(source,"optionId")));
          price.addProperty("priceDeltaMinor",minor(value(source,"amount")));optionPrices.add(price);
        }body.add("prices",optionPrices);break;
      case "image":
        required(body,draft,"alt",255);integer(body,draft,"focusX",0,100);integer(body,draft,"focusY",0,100);
        integer(body,draft,"rotation",-180,180);
        BigDecimal zoom=new BigDecimal(value(draft,"zoom"));
        if(zoom.compareTo(BigDecimal.ONE)<0||zoom.compareTo(new BigDecimal("3"))>0)throw new IllegalArgumentException("Zoom must be between 1 and 3.");
        body.addProperty("zoom",zoom);break;
      default:throw new IllegalArgumentException("Unsupported menu editor.");
    }
    if(draft.has("version")&&!draft.get("version").isJsonNull())integer(body,draft,"version",0,Long.MAX_VALUE);
    return body;
  }
  private static void status(JsonObject out,JsonObject in){String status=value(in,"status");if(!STATUSES.contains(status))throw new IllegalArgumentException("Choose a publication status.");out.addProperty("status",status);}
  private static void required(JsonObject out,JsonObject in,String key,int max){
    String v=value(in,key);if(v.trim().isEmpty()||v.length()>max)throw new IllegalArgumentException(key+": required, maximum "+max+" characters.");out.addProperty(key,v);
  }
  private static void optional(JsonObject out,JsonObject in,String key,int max){
    String v=value(in,key);if(v.length()>max)throw new IllegalArgumentException(key+" is too long.");
    if(v.isEmpty())out.add(key,JsonNull.INSTANCE);else out.addProperty(key,v);
  }
  private static void slug(JsonObject out,JsonObject in,String key,int max){required(out,in,key,max);if(!value(in,key).matches("[a-z0-9]+(-[a-z0-9]+)*"))throw new IllegalArgumentException(key+": use lowercase words separated by hyphens.");}
  private static void bool(JsonObject out,JsonObject in,String key){
    String value=value(in,key);if(!value.equals("true")&&!value.equals("false"))throw new IllegalArgumentException("Choose "+key);out.addProperty(key,Boolean.parseBoolean(value));
  }
  private static void integer(JsonObject out,JsonObject in,String key,long min,long max){
    try{long v=Long.parseLong(value(in,key));if(v<min||v>max)throw new NumberFormatException();out.addProperty(key,v);}
    catch(NumberFormatException failure){throw new IllegalArgumentException(key+": use a whole number from "+min+" to "+max+".");}
  }
  private static void order(JsonObject out,JsonObject in){integer(out,in,"displayOrder",0,Integer.MAX_VALUE);}
  private static void time(JsonObject out,JsonObject in,String key){
    String v=value(in,key);if(v.isEmpty()){out.add(key,JsonNull.INSTANCE);return;}
    LocalTime time=LocalTime.parse(v);if(time.getNano()!=0)throw new IllegalArgumentException("Use whole seconds.");
    out.addProperty(key,time.toString());
  }
  private static void instant(JsonObject out,JsonObject in,String key){
    String v=value(in,key);if(v.isEmpty())out.add(key,JsonNull.INSTANCE);else out.addProperty(key,Instant.parse(v).toString());
  }
  private RestaurantMenuApi(){}
}
