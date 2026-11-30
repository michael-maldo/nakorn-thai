package dev.techlabs.staffplatform.features.restaurantmenu;

import android.app.Application;
import android.os.*;
import androidx.lifecycle.*;
import com.google.gson.*;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import static dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuApi.*;

/** Catalog, filters and non-secret drafts survive rotation; operations are bound to one ADMIN session. */
public final class RestaurantMenuViewModel extends ViewModel {
  private final RestaurantMenuRepository repository;
  private final Executor ui;
  private final AutoCloseable subscription;
  private final MutableLiveData<RestaurantMenuState> state=new MutableLiveData<>();
  private RestaurantMenuRepository.Catalog catalog;
  private String key,status="current",itemId,collectionId,kind,message="",path,method,imageUri;
  private String itemQuery="",collectionQuery="",section="overview",membershipQuery="";
  private final Map<String,String> errors=new LinkedHashMap<>();
  private JsonObject draft,baseline;
  private CollectionAvailabilityDates availabilityDates;
  private JsonArray assignments=new JsonArray();
  private boolean busy,closed,needsReload,existing,assignmentsLoaded;
  static final int COMBINATIONS_TAB = 2;
  private int tab,formRevision;
  private long generation;
  public static ViewModelProvider.Factory factory(Application application){
    return new ViewModelProvider.Factory(){
      @Override public <T extends ViewModel>T create(Class<T> type){
        Handler handler=new Handler(Looper.getMainLooper());
        return type.cast(new RestaurantMenuViewModel(((StaffPlatformApplication)application).restaurantMenu(),handler::post));
      }
    };
  }
  public RestaurantMenuViewModel(RestaurantMenuRepository repository,Executor ui){
    this.repository=repository;this.ui=ui;key=repository.sessionKey();
    subscription=repository.observeSession(()->ui.execute(this::sessionChanged));publish();load();
  }
  public LiveData<RestaurantMenuState> state(){return state;}
  public RestaurantMenuState current(){return state.getValue();}
  boolean allowed(){return key!=null&&key.equals(repository.sessionKey());}
  private boolean editable(){return allowed()&&!closed&&!busy&&!needsReload&&catalog!=null;}
  private boolean dirty(){
    if(draft==null)return false;if(imageUri!=null)return true;
    if(availabilityDates!=null&&availabilityDates.dirty())return true;
    if(!existing&&!Arrays.asList("item","collection","newGroup").contains(kind))return true;
    try{return !request(kind,draft).equals(request(kind,baseline));}
    catch(RuntimeException invalid){return !draft.equals(baseline);}
  }
  private void publish(){
    String feedback=message;
    if(catalog!=null&&catalog.optionsError!=null)feedback+=(feedback.isEmpty()?"":"\n")+catalog.optionsError;
    state.setValue(new RestaurantMenuState(catalog,busy,allowed(),dirty(),needsReload,tab,
        formRevision,tab==0?itemQuery:collectionQuery,status,itemId,collectionId,kind,feedback,draft,assignments,imageUri,section,membershipQuery,errors));
  }
  private void sessionChanged(){
    if(closed||allowed())return;
    generation++;key=null;catalog=null;draft=baseline=null;availabilityDates=null;assignments=new JsonArray();imageUri=null;
    itemId=collectionId=kind=null;section="overview";tab=0;errors.clear();busy=false;formRevision++;message="Session changed. Sign in again.";publish();
  }
  public void query(String query){if(tab==0)itemQuery=query;else collectionQuery=query;publish();}
  public void membershipQuery(String query){membershipQuery=query;publish();}
  public void status(String status){if(Arrays.asList("current","all","DRAFT","PUBLISHED","ARCHIVED").contains(status)){this.status=status;publish();}}
  public void tab(int value){if(!dirty()&&!busy&&value>=0&&value<=COMBINATIONS_TAB){tab=value;publish();}}
  public void load(){
    if(closed||busy||!allowed())return;
    busy=true;message="";long ticket=++generation;publish();
    repository.load(key).whenComplete((data,error)->ui.execute(()->loaded(ticket,data,error)));
  }
  private void loaded(long ticket,RestaurantMenuRepository.Catalog data,Throwable error){
    if(!valid(ticket))return;
    busy=false;
    if(error!=null||data==null){failure(error,false);return;}
    catalog=data;needsReload=false;
    if(itemId!=null)openItem(itemId,section);else if(collectionId!=null)openCollection(collectionId,section);else publish();
  }
  private boolean valid(long ticket){
    if(closed||ticket!=generation)return false;
    if(!allowed()){sessionChanged();return false;}return true;
  }
  private void begin(String kind,String path,String method,JsonObject values,boolean existing){
    this.kind=kind;this.path=path;this.method=method;this.existing=existing;
    draft=values.deepCopy();baseline=values.deepCopy();imageUri=null;message="";errors.clear();
    resetAvailabilityDates();formRevision++;publish();
  }
  public void openItem(String id){openItem(id,"overview");}
  private void openItem(String id,String targetSection){
    if(!editable())return;
    if(id==null&&array(catalog.menu,"categories").isEmpty()){message="Creating an item requires a category. Ask the backend administrator to configure categories, then refresh.";publish();return;}
    generation++;tab=0;section=targetSection;itemId=id;collectionId=null;JsonObject item=id==null?null:find(array(catalog.menu,"items"),id);
    if(id!=null&&item==null){backToList();return;}
    JsonObject values=item==null?blankItem():item.deepCopy();
    begin("item","/items"+(id==null?"":"/"+uuid(id)),id==null?"POST":"PUT",values,item!=null);
    assignments=new JsonArray();assignmentsLoaded=false;
    if(id!=null&&section.equals("options")&&catalog.groups!=null)loadAssignments(id);
    else if(id!=null&&section.equals("images"))child("image",null,null);
  }
  private void loadAssignments(String id){
    busy=true;publish();final long ticket=generation;repository.assignments(key,id).whenComplete((data,error)->ui.execute(()->{
      if(!valid(ticket)||!Objects.equals(id,itemId))return;
      busy=false;if(error!=null){needsReload=true;failure(error,false);return;}
      assignments=data==null?new JsonArray():data;assignmentsLoaded=true;formRevision++;publish();
      if(section.equals("images"))child("image",null,null);
    }));
  }
  private JsonObject blankItem(){
    JsonObject d=new JsonObject();d.addProperty("name","");d.addProperty("slug","");d.addProperty("description","");
    JsonArray categories=array(catalog.menu,"categories");d.addProperty("categoryId",categories.isEmpty()?"":id(categories.get(0).getAsJsonObject()));
    d.addProperty("status","DRAFT");d.addProperty("available",true);d.addProperty("displayOrder",0);
    d.add("collectionIds",new JsonArray());d.add("prices",new JsonArray());return d;
  }
  JsonObject collectionRow(){
    if(catalog==null)return null;
    for(JsonElement e:catalog.collections)if(id(e.getAsJsonObject().getAsJsonObject("collection")).equals(collectionId))return e.getAsJsonObject();return null;
  }
  public void openCollection(String id){openCollection(id,"overview");}
  private void openCollection(String id,String targetSection){
    if(!editable())return;tab=1;section=targetSection;collectionId=id;itemId=null;
    JsonObject row=collectionRow(),resource=row==null?null:row.getAsJsonObject("collection");
    if(id!=null&&row==null){backToList();return;}
    JsonObject d=resource==null?new JsonObject():resource.getAsJsonObject("data").deepCopy();
    if(resource==null){
      d.addProperty("name","");d.addProperty("slug","");d.addProperty("description","");d.addProperty("status","DRAFT");
      d.addProperty("active",true);d.addProperty("displayOrder",0);
      d.addProperty("timezone",catalog.collections.isEmpty()?"":value(catalog.collections.get(0).getAsJsonObject(),"restaurantTimezone"));
    }else d.add("version",resource.get("version"));
    begin("collection","/collections"+(id==null?"":"/"+uuid(id)),id==null?"POST":"PUT",d,resource!=null);
  }
  public void child(String childKind,JsonObject resource,String childParent){
    if(!editable()||dirty())return;
    if(Arrays.asList("assignment","newGroup","choice").contains(childKind)&&catalog.groups==null){publish();return;}
    JsonObject d=resource==null?new JsonObject():resource.getAsJsonObject("data").deepCopy();
    if(resource!=null)d.add("version",resource.get("version"));
    String resourceId=resource==null?"":id(resource);
    String prefix;String verb=resource==null?"POST":"PUT";
    switch(childKind){
      case "schedule":
        prefix="/collections/"+collectionId+"/schedules";
        if(resource==null){d.addProperty("ruleType","WEEKLY");d.addProperty("dayOfWeek",1);d.addProperty("active",true);d.addProperty("displayOrder",0);}break;
      case "placement":
        prefix="/collections/"+collectionId+"/categories";
        if(resource==null){JsonArray categories=array(catalog.menu,"categories");d.addProperty("categoryId",categories.isEmpty()?"":id(categories.get(0).getAsJsonObject()));d.addProperty("displayOrder",0);}break;
      case "membership":
        prefix="/collections/"+collectionId+"/items";verb="PUT";
        if(resource==null){d.addProperty("itemId","");d.addProperty("displayOrder",0);}
        else d.addProperty("itemId",resourceId);break;
      case "choice":
        prefix="/option-groups/"+uuid(childParent)+"/options";
        if(resource==null){d.addProperty("name","");d.addProperty("code","");d.addProperty("active",true);d.addProperty("displayOrder",0);}break;
      case "newGroup":
        prefix="/items/"+itemId+"/option-groups";
        d.addProperty("name","");d.addProperty("code","");d.addProperty("selectionType","SINGLE");d.addProperty("maxSelections",1);d.addProperty("displayOrder",0);
        JsonArray options=new JsonArray();options.add(blankChoice());d.add("options",options);break;
      case "assignment":
        JsonObject groupRow=null;for(JsonElement e:catalog.groups)if(id(e.getAsJsonObject().getAsJsonObject("group")).equals(childParent))groupRow=e.getAsJsonObject();
        if(groupRow==null)return;
        JsonObject group=groupRow.getAsJsonObject("group");
        prefix="/items/"+itemId+"/option-groups";resourceId=childParent;verb="PUT";
        if(resource==null){boolean single=value(group.getAsJsonObject("data"),"selectionType").equals("SINGLE");
          d.addProperty("minSelections",single?1:0);d.addProperty("maxSelections",single?1:5);d.addProperty("displayOrder",0);}
        d.addProperty("_single",value(group.getAsJsonObject("data"),"selectionType").equals("SINGLE"));
        d.addProperty("_groupName",value(group.getAsJsonObject("data"),"name"));
        d.add("groupVersion",group.get("version"));JsonArray prices=new JsonArray();
        for(JsonElement e:array(groupRow,"options")){
          JsonObject option=e.getAsJsonObject(), price=new JsonObject();String optionId=id(option);
          price.addProperty("optionId",optionId);price.addProperty("name",value(option.getAsJsonObject("data"),"name"));
          price.addProperty("amount","");
          for(JsonElement p:array(d,"prices"))if(value(p.getAsJsonObject(),"optionId").equals(optionId))
            price.addProperty("amount",new BigDecimal(value(p.getAsJsonObject(),"priceDeltaMinor")).movePointLeft(2).toPlainString());
          prices.add(price);
        }d.add("prices",prices);break;
      case "image":
        prefix="/items/"+itemId+"/image";verb="UPLOAD";JsonObject selected=find(array(catalog.menu,"items"),itemId);
        JsonObject image=selected.has("image")&&!selected.get("image").isJsonNull()?selected.getAsJsonObject("image"):new JsonObject();
        d=image.deepCopy();d.add("version",selected.get("version"));
        if(value(d,"alt").isEmpty())d.addProperty("alt",value(selected,"name"));
        if(!d.has("focusX"))d.addProperty("focusX",50);if(!d.has("focusY"))d.addProperty("focusY",50);
        if(!d.has("zoom"))d.addProperty("zoom",1);if(!d.has("rotation"))d.addProperty("rotation",0);break;
      default:return;
    }
    section=childKind.equals("image")?"images":Arrays.asList("assignment","newGroup","choice").contains(childKind)?"options":childKind.equals("schedule")?"availability":childKind.equals("placement")?"categories":"items";
    begin(childKind,prefix+(resourceId.isEmpty()?"":"/"+uuid(resourceId)),verb,d,resource!=null||childKind.equals("image"));
  }
  private JsonObject blankChoice(){JsonObject d=new JsonObject();d.addProperty("name","");d.addProperty("code","");d.addProperty("amount","0.00");return d;}
  public void addChoice(){if(editable()&&"newGroup".equals(kind)&&array(draft,"options").size()<100){draft.getAsJsonArray("options").add(blankChoice());formRevision++;publish();}}
  public void removeChoice(int index){if(editable()&&"newGroup".equals(kind)&&array(draft,"options").size()>1){draft.getAsJsonArray("options").remove(index);formRevision++;publish();}}
  public void standardPrice(){
    if(editable()&&"item".equals(kind)&&array(draft,"prices").isEmpty()){
      JsonObject price=new JsonObject();price.addProperty("name","Standard");price.addProperty("amount","");
      JsonArray prices=new JsonArray();prices.add(price);draft.add("prices",prices);formRevision++;publish();
    }
  }
  public void change(String field,String value){
    if(!editable()||draft==null)return;
    String[] parts=field.split("/");
    if(parts.length==3){JsonObject entry=draft.getAsJsonArray(parts[0]).get(Integer.parseInt(parts[1])).getAsJsonObject();entry.addProperty(parts[2],value);}
    else draft.addProperty(field,value);
    if(field.equals("selectionType")){draft.addProperty("maxSelections",value.equals("SINGLE")?1:5);formRevision++;}
    if(field.equals("ruleType")){draft.remove("dayOfWeek");draft.remove("specificDate");if(value.equals("WEEKLY"))draft.addProperty("dayOfWeek",1);formRevision++;}
    errors.remove(field);message="";publish();
  }
  private void resetAvailabilityDates(){
    availabilityDates="collection".equals(kind)&&draft!=null
        ?new CollectionAvailabilityDates(draft,value(collectionRow(),"restaurantTimezone")):null;
  }
  CollectionAvailabilityDates availabilityDates(){return availabilityDates;}
  private boolean dateEditable(int revision){
    return editable()&&"collection".equals(kind)&&section.equals("availability")
        &&availabilityDates!=null&&revision==formRevision;
  }
  void availabilityEnabled(String field,boolean enabled,int revision){
    if(!dateEditable(revision))return;
    availabilityDates.enabled(field,enabled);availabilityChanged();
  }
  void availabilityDate(String field,java.time.LocalDate date,int revision){
    if(!dateEditable(revision)||!availabilityDates.get(field).enabled||availabilityDates.get(field).local==null)return;
    availabilityDates.date(field,date);availabilityChanged();
  }
  void availabilityTime(String field,int hour,int minute,int revision){
    if(!dateEditable(revision)||!availabilityDates.get(field).enabled||availabilityDates.get(field).local==null)return;
    availabilityDates.time(field,hour,minute);availabilityChanged();
  }
  void availabilityOffset(String field,java.time.ZoneOffset offset,int revision){
    if(!dateEditable(revision))return;
    availabilityDates.offset(field,offset);availabilityChanged();
  }
  private void availabilityChanged(){
    errors.remove("startsAt");errors.remove("endsAt");message="";
    // Invalid local drafts stay in the ViewModel for correction, never in an API request.
    if(availabilityDates.errors().isEmpty())availabilityDates.apply(draft);
    publish();
  }
  public void membership(String id,boolean checked){
    if(!editable()||!"item".equals(kind))return;
    JsonArray values=new JsonArray();for(JsonElement e:array(draft,"collectionIds"))if(!e.getAsString().equals(id))values.add(e);
    if(checked)values.add(id);draft.add("collectionIds",values);publish();
  }
  public void imageSelected(String uri){if(editable()&&"image".equals(kind)){imageUri=uri;draft.addProperty("focusX",50);draft.addProperty("focusY",50);draft.addProperty("zoom",1);draft.addProperty("rotation",0);formRevision++;publish();}}
  public void imageError(String error){message=error;publish();}
  public CompletableFuture<byte[]> image(String path){return repository.image(key,path);}
  public void save(){
    if(!editable()||draft==null||"image".equals(kind))return;
    try{
      if(availabilityDates!=null){
        Map<String,String> dateErrors=availabilityDates.errors();
        if(!dateErrors.isEmpty()){errors.clear();errors.putAll(dateErrors);message=dateErrors.values().iterator().next();publish();return;}
        availabilityDates.apply(draft);
      }
      JsonObject body=request(kind,draft);String target=path;
      if(kind.equals("membership"))target="/collections/"+collectionId+"/items/"+uuid(value(draft,"itemId"));
      mutate(method,target,body);
    }catch(RuntimeException failure){validationFailure(failure);}
  }
  public void upload(byte[] bytes,String mime){uploadPrepared(CompletableFuture.completedFuture(new MenuImageFiles.Upload(bytes,mime)));}
  public void uploadPrepared(CompletableFuture<MenuImageFiles.Upload> preparation){
    if(!editable()||!"image".equals(kind))return;
    try{
      if(imageUri==null&&value(draft,"url").isEmpty()){message="Choose an image first.";publish();return;}
      JsonObject body=request(kind,draft);Map<String,String> fields=new LinkedHashMap<>();
      for(Map.Entry<String,JsonElement> e:body.entrySet())fields.put(e.getKey(),e.getValue().getAsString());
      busy=true;message="";long ticket=++generation;String selectedItem=itemId;publish();
      preparation.whenComplete((photo,prepareError)->ui.execute(()->{
        if(!valid(ticket))return;
        if(prepareError!=null){busy=false;message="Image could not be read. Choose a valid JPEG or PNG up to 8 MB and 16 megapixels.";publish();return;}
        repository.upload(key,selectedItem,fields,photo.bytes,photo.mime)
            .whenComplete((ignored,error)->ui.execute(()->committed(ticket,new JsonObject(),error)));
      }));
    }catch(RuntimeException failure){validationFailure(failure);}
  }
  public void remove(String path,long version){if(editable()&&!dirty())mutate("DELETE",path+"?version="+version,null);}
  private void mutate(String method,String path,JsonObject body){
    busy=true;message="";long ticket=++generation;publish();
    repository.mutate(key,method,path,body).whenComplete((result,error)->ui.execute(()->committed(ticket,result,error)));
  }
  private void committed(long ticket,JsonObject result,Throwable error){
    if(!valid(ticket))return;
    busy=false;if(error!=null){failure(error,true);return;}
    boolean createdItem=kind!=null&&kind.equals("item")&&itemId==null&&result!=null;
    if(createdItem)itemId=value(result,"id");
    final String returnSection=createdItem?"options":section;
    if(kind!=null&&kind.equals("collection")&&collectionId==null&&result!=null)collectionId=value(result,"id");
    imageUri=null;needsReload=true;message="Saved. Refreshing authoritative menu…";publish();
    busy=true;publish();repository.load(key).whenComplete((data,readError)->ui.execute(()->{
      if(!valid(ticket))return;busy=false;
      if(readError!=null){message="Saved successfully, but refreshing failed. Reload before editing again.";publish();return;}
      catalog=data;needsReload=false;
      if(itemId!=null)openItem(itemId,returnSection);else if(collectionId!=null)openCollection(collectionId,returnSection);else{draft=baseline=null;kind=null;}
      message="Menu saved.";publish();
    }));
  }
  private void failure(Throwable error,boolean mutation){
    while(error instanceof CompletionException&&error.getCause()!=null)error=error.getCause();
    int status=error instanceof ApiFailure?((ApiFailure)error).status:0;
    if(status==401||status==403){key=null;sessionChanged();return;}
    needsReload|=mutation&&(status==409||status==0||status>=500);
    if(error instanceof MenuResponseException
        ||error instanceof dev.techlabs.staffplatform.shared.network.MenuReadDiagnostics.Failure)
      message=error.getMessage();
    else message=status==409?"Menu changed or slug already exists. Reload before saving again."
        :status==400?"The server rejected these fields. Check values, category, memberships and option rules."
        :status>0?"Menu request returned HTTP "+status+". Refresh; if this persists, contact the backend administrator."
        :"Menu could not be loaded or saved ("+(error==null?"incomplete response":error.getClass().getSimpleName())+"). Check connectivity and refresh.";
    if(needsReload)message+=" The write may have completed. Reload before another change; edits are retained.";
    publish();
  }
  public void cancel(){
    if(busy)return;
    if(needsReload){discard();return;}
    if(Arrays.asList("item","collection","image").contains(kind)){discard();return;}
    discardToSection(section);
  }
  public void discard(){if(!busy){draft=baseline==null?null:baseline.deepCopy();resetAvailabilityDates();imageUri=null;message="";errors.clear();formRevision++;publish();}}
  public void backToList(){
    if(busy)return;section="overview";errors.clear();itemId=collectionId=kind=null;draft=baseline=null;availabilityDates=null;assignments=new JsonArray();imageUri=null;message="";formRevision++;publish();
  }
  /** Section navigation is presentation state; persistence still uses the existing complete DTO. */
  public void section(String target){
    if(!editable()||dirty())return;
    List<String> allowedSections=itemId!=null?Arrays.asList("overview","pricing","options","collections","images")
        :Arrays.asList("overview","items","categories","availability");
    if(!allowedSections.contains(target))return;
    section=target;
    if(itemId!=null){
      JsonObject item=find(array(catalog.menu,"items"),itemId);
      begin("item","/items/"+itemId,"PUT",item,true);
      if(target.equals("images"))child("image",null,null);
      if(target.equals("options")&&!assignmentsLoaded&&catalog.groups!=null)loadAssignments(itemId);
    }else if(collectionId!=null){
      JsonObject resource=collectionRow().getAsJsonObject("collection"),data=resource.getAsJsonObject("data").deepCopy();
      data.add("version",resource.get("version"));begin("collection","/collections/"+collectionId,"PUT",data,true);
    }
  }
  public void discardToSection(String target){
    if(busy)return;draft=baseline=null;imageUri=null;errors.clear();section(target);
  }
  private void validationFailure(RuntimeException failure){
    message=failure.getMessage()==null?"Check the fields.":failure.getMessage();errors.clear();
    String field="";
    for(String key:Arrays.asList("name","slug","description","categoryId","displayOrder","code","minSelections","maxSelections","alt","focusX","focusY","zoom","rotation"))
      if(message.startsWith(key+":")||message.startsWith(key+" "))field=key;
    if(field.isEmpty()&&draft!=null){
      for(String list:Arrays.asList("prices","options")){
        int i=0;for(JsonElement e:array(draft,list)){
          JsonObject row=e.getAsJsonObject();
          if(row.has("amount")&&!value(row,"amount").isEmpty())try{money(value(row,"amount"));}catch(IllegalArgumentException invalid){field=list+"/"+i+"/amount";}
          i++;
        }
      }
    }
    if(!field.isEmpty())errors.put(field,message);publish();
  }
  @Override protected void onCleared(){closed=true;generation++;try{subscription.close();}catch(Exception ignored){}}
}
