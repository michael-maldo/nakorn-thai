package dev.techlabs.staffplatform.features.restaurantmenu;

import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import android.text.*;
import com.google.gson.*;
import dev.techlabs.staffplatform.R;
import java.util.*;
import static dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuApi.*;

/** Resource landing sections and focused action rows, following the React editor hierarchy. */
final class MenuRelatedPanels {
  private final RestaurantMenuFragment host;
  private final LinearLayout parent;
  private final RestaurantMenuState state;
  MenuRelatedPanels(RestaurantMenuFragment host,LinearLayout parent,RestaurantMenuState state){this.host=host;this.parent=parent;this.state=state;}
  void render(){
    if(state.kind.equals("item")&&state.itemId!=null){
      if(state.section.equals("overview")&&!value(state.draft,"status").equals("ARCHIVED")){
        host.heading(parent,"Archive item");host.label(parent,host.getString(R.string.mp_archive_hint));
        host.button(parent,R.string.menu_archive,"menu.archive",()->host.remove("/items/"+state.itemId,Long.parseLong(value(state.draft,"version"))));
      }else if(state.section.equals("options"))options();
    }
    if(state.kind.equals("collection")&&state.collectionId!=null){
      switch(state.section){
        case "items":memberships();break;
        case "categories":placements();break;
        case "availability":schedules();break;
        default:break;
      }
    }
  }
  private LinearLayout actions(LinearLayout box){
    LinearLayout row=new LinearLayout(box.getContext());row.setOrientation(host.twoColumns()?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
    box.addView(row,new LinearLayout.LayoutParams(-1,-2));return row;
  }
  private LinearLayout card(){
    LinearLayout box=new LinearLayout(parent.getContext());box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(host.dp(16),host.dp(12),host.dp(16),host.dp(12));box.setBackgroundResource(R.drawable.menu_parity_surface);
    LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.bottomMargin=host.dp(12);parent.addView(box,params);return box;
  }
  private void empty(int title,int hint){
    LinearLayout box=card();host.heading(box,host.getString(title));host.label(box,host.getString(hint));
  }
  private void disabledLast(LinearLayout row,boolean disabled){if(disabled)row.getChildAt(row.getChildCount()-1).setTag(R.id.menuRelated,Boolean.TRUE);}
  private void options(){
    host.heading(parent,host.getString(R.string.mp_options));host.label(parent,host.getString(R.string.menu_option_hint));
    host.button(parent,R.string.mp_reload_options,"menu.reloadOptions",()->host.reload());
    if(state.catalog.groups==null){host.label(parent,state.catalog.optionsError);return;}
    LinearLayout buttons=actions(parent);
    host.button(buttons,R.string.menu_new_group,"menu.newGroup",()->host.model.child("newGroup",null,null));
    host.button(buttons,R.string.mp_reuse_group,"menu.reuseGroup",()->host.choose("reuse",null));
    boolean unused=false;for(JsonElement e:state.catalog.groups){
      JsonObject g=e.getAsJsonObject().getAsJsonObject("group");
      if(find(state.assignments,id(g))==null&&Boolean.parseBoolean(value(g.getAsJsonObject("data"),"active")))unused=true;
    }disabledLast(buttons,!unused);
    if(state.busy){host.label(parent,"Loading option groups…");return;}
    if(state.assignments.isEmpty()){empty(R.string.mp_no_options,R.string.mp_no_options_hint);return;}
    for(JsonElement e:state.assignments){
      JsonObject assignment=e.getAsJsonObject(),groupRow=null;
      for(JsonElement row:state.catalog.groups)if(id(row.getAsJsonObject().getAsJsonObject("group")).equals(id(assignment)))groupRow=row.getAsJsonObject();
      if(groupRow==null)continue;
      JsonObject group=groupRow.getAsJsonObject("group"),data=assignment.getAsJsonObject("data");
      LinearLayout box=card();host.heading(box,value(group.getAsJsonObject("data"),"name"));
      host.label(box,(data.get("minSelections").getAsInt()>0?"Required choice":"Optional extras")+" · "+(value(group.getAsJsonObject("data"),"selectionType").equals("SINGLE")?"Choose one":"Up to "+value(data,"maxSelections")+" extras"));
      for(JsonElement option:array(groupRow,"options")){
        JsonObject choice=option.getAsJsonObject();String price=host.getString(R.string.mp_not_enabled);
        for(JsonElement p:array(data,"prices"))if(value(p.getAsJsonObject(),"optionId").equals(id(choice)))price="+"+cents(p.getAsJsonObject().get("priceDeltaMinor"));
        host.label(box,value(choice.getAsJsonObject("data"),"name")+"   "+price);
      }
      LinearLayout row=actions(box);String groupId=id(group);
      host.button(row,R.string.mp_edit_prices,"menu.assign."+groupId,()->host.model.child("assignment",assignment,groupId));
      host.button(row,R.string.mp_edit_choices,"menu.shared."+groupId,()->host.choose("shared",groupId));
      host.button(row,R.string.mp_remove_group,"menu.unassign."+groupId,()->host.remove("/items/"+state.itemId+"/option-groups/"+groupId,assignment.get("version").getAsLong()));
    }
  }
  private void memberships(){
    JsonObject collection=host.model.collectionRow();
    host.heading(parent,"Collection items");host.label(parent,host.getString(R.string.mp_collection_items_hint));
    host.button(parent,R.string.menu_add_membership,"menu.addMembership",()->host.model.child("membership",null,null));
    boolean available=false;for(JsonElement item:array(state.catalog.menu,"items"))if(find(array(collection,"memberships"),id(item.getAsJsonObject()))==null)available=true;
    disabledLast(parent,!available);
    com.google.android.material.textfield.TextInputLayout input=new com.google.android.material.textfield.TextInputLayout(parent.getContext());
    input.setHint(R.string.mp_find_item);
    com.google.android.material.textfield.TextInputEditText edit=new com.google.android.material.textfield.TextInputEditText(input.getContext());
    edit.setTag("menu.membershipSearch");edit.setSaveEnabled(false);edit.setText(state.membershipQuery);input.addView(edit);parent.addView(input);
    LinearLayout rows=new LinearLayout(parent.getContext());rows.setOrientation(LinearLayout.VERTICAL);parent.addView(rows);membershipRows(rows,state.membershipQuery);
    edit.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int c,int after){}public void afterTextChanged(Editable e){}
      public void onTextChanged(CharSequence s,int a,int before,int count){host.model.membershipQuery(s.toString());membershipRows(rows,s.toString());}
    });
  }
  private void membershipRows(LinearLayout rows,String query){
    rows.removeAllViews();JsonObject collection=host.model.collectionRow();int count=0;
    for(JsonElement e:array(collection,"memberships")){
      JsonObject member=e.getAsJsonObject(),data=member.getAsJsonObject("data");String itemName=name(array(state.catalog.menu,"items"),id(member));
      if(!itemName.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))continue;count++;
      JsonObject item=find(array(state.catalog.menu,"items"),id(member));String category=item==null?"":value(item,"categoryId");
      if(!value(data,"collectionCategoryId").isEmpty()){
        JsonObject p=find(array(collection,"categories"),value(data,"collectionCategoryId"));if(p!=null)category=value(p.getAsJsonObject("data"),"categoryId");
      }
      host.heading(rows,itemName);host.label(rows,name(array(state.catalog.menu,"categories"),category)+" · "+(value(data,"priceOverrideMinor").isEmpty()?host.getString(R.string.mp_use_item_price):cents(data.get("priceOverrideMinor")))+" · Order "+value(data,"displayOrder"));
      resourceActions(rows,"membership","items",member);
    }
    if(count==0)host.label(rows,host.getString(R.string.mp_no_members));
  }
  private void placements(){
    JsonObject collection=host.model.collectionRow();host.heading(parent,host.getString(R.string.menu_placements));host.label(parent,host.getString(R.string.mp_category_hint));
    List<String> unused=new ArrayList<>();for(JsonElement e:array(state.catalog.menu,"categories")){
      String categoryId=id(e.getAsJsonObject());boolean used=false;
      for(JsonElement p:array(collection,"categories"))if(value(p.getAsJsonObject().getAsJsonObject("data"),"categoryId").equals(categoryId))used=true;
      if(!used)unused.add(categoryId);
    }
    host.button(parent,R.string.menu_add_placement,"menu.addPlacement",()->{host.model.child("placement",null,null);if(!unused.isEmpty())host.model.change("categoryId",unused.get(0));});
    disabledLast(parent,unused.isEmpty());
    if(array(collection,"categories").isEmpty()){empty(R.string.mp_no_placements,R.string.mp_no_placements_hint);return;}
    for(JsonElement e:array(collection,"categories")){
      JsonObject placement=e.getAsJsonObject(),data=placement.getAsJsonObject("data");int assigned=0;
      for(JsonElement m:array(collection,"memberships"))if(value(m.getAsJsonObject().getAsJsonObject("data"),"collectionCategoryId").equals(id(placement)))assigned++;
      host.heading(parent,name(array(state.catalog.menu,"categories"),value(data,"categoryId")));
      host.label(parent,"Order "+value(data,"displayOrder")+" · "+host.getString(R.string.mp_assigned_items)+": "+assigned);
      LinearLayout row=resourceActions(parent,"placement","categories",placement);disabledLast(row,assigned>0);
      if(assigned>0)host.label(parent,host.getString(R.string.mp_reassign_hint));
    }
  }
  private void schedules(){
    JsonObject collection=host.model.collectionRow();host.heading(parent,"Collection schedule");host.label(parent,host.getString(R.string.menu_schedule_hint));
    host.button(parent,R.string.menu_add_schedule,"menu.addSchedule",()->host.model.child("schedule",null,null));
    if(array(collection,"schedules").isEmpty()){empty(R.string.mp_no_schedules,R.string.mp_no_schedules_hint);return;}
    for(JsonElement e:array(collection,"schedules")){
      JsonObject resource=e.getAsJsonObject(),data=resource.getAsJsonObject("data");
      String day=value(data,"ruleType").equals("WEEKLY")?host.getResources().getStringArray(R.array.rs_weekdays)[data.get("dayOfWeek").getAsInt()-1]:value(data,"specificDate");
      host.heading(parent,day);String window=value(data,"startTime").isEmpty()?host.getString(R.string.mp_all_day):value(data,"startTime")+" – "+value(data,"endTime");
      if(!value(data,"startTime").isEmpty()&&value(data,"startTime").compareTo(value(data,"endTime"))>0)window+=" · "+host.getString(R.string.mp_next_day);
      host.label(parent,window+" · "+host.getString(Boolean.parseBoolean(value(data,"active"))?R.string.mp_active:R.string.mp_inactive)+" · Order "+value(data,"displayOrder"));
      resourceActions(parent,"schedule","schedules",resource);
    }
  }
  private LinearLayout resourceActions(LinearLayout box,String kind,String route,JsonObject resource){
    LinearLayout row=actions(box);
    host.button(row,R.string.menu_edit,"menu.edit."+kind+"."+id(resource),()->host.model.child(kind,resource,null));
    host.button(row,R.string.menu_remove,"menu.remove."+kind+"."+id(resource),()->host.remove("/collections/"+state.collectionId+"/"+route+"/"+id(resource),resource.get("version").getAsLong()));
    return row;
  }
}
