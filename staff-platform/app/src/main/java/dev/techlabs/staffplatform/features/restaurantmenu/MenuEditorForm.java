package dev.techlabs.staffplatform.features.restaurantmenu;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.*;
import com.google.gson.*;
import dev.techlabs.staffplatform.R;
import java.util.*;
import static dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuApi.*;

/** Native controls for a small explicit set of backend DTOs, never an arbitrary JSON editor. */
final class MenuEditorForm {
  private static final Map<String,Integer> LABELS=new HashMap<>();
  static {
    LABELS.put("name",R.string.menu_field_name);
    LABELS.put("slug",R.string.menu_field_slug);
    LABELS.put("description",R.string.menu_field_description);
    LABELS.put("categoryId",R.string.menu_field_categoryid);
    LABELS.put("status",R.string.menu_field_status);
    LABELS.put("available",R.string.menu_field_available);
    LABELS.put("displayOrder",R.string.menu_field_displayorder);
    LABELS.put("active",R.string.menu_field_active);
    LABELS.put("timezone",R.string.menu_field_timezone);
    LABELS.put("startsAt",R.string.menu_field_startsat);
    LABELS.put("endsAt",R.string.menu_field_endsat);
    LABELS.put("dailyCutoffTime",R.string.menu_field_dailycutofftime);
    LABELS.put("ruleType",R.string.menu_field_ruletype);
    LABELS.put("dayOfWeek",R.string.menu_field_dayofweek);
    LABELS.put("specificDate",R.string.menu_field_specificdate);
    LABELS.put("startTime",R.string.menu_field_starttime);
    LABELS.put("endTime",R.string.menu_field_endtime);
    LABELS.put("itemId",R.string.menu_field_itemid);
    LABELS.put("collectionCategoryId",R.string.menu_field_collectioncategoryid);
    LABELS.put("priceOverrideMinor",R.string.menu_field_priceoverrideminor);
    LABELS.put("code",R.string.menu_field_code);
    LABELS.put("selectionType",R.string.menu_field_selectiontype);
    LABELS.put("minSelections",R.string.menu_field_minselections);
    LABELS.put("maxSelections",R.string.menu_field_maxselections);
    LABELS.put("alt",R.string.menu_field_alt);
    LABELS.put("focusX",R.string.menu_field_focusx);
    LABELS.put("focusY",R.string.menu_field_focusy);
    LABELS.put("zoom",R.string.menu_field_zoom);
    LABELS.put("rotation",R.string.menu_field_rotation);
  }
  private final RestaurantMenuFragment host;
  private final LinearLayout parent;
  private final RestaurantMenuState state;
  MenuEditorForm(RestaurantMenuFragment host,LinearLayout parent,RestaurantMenuState state){this.host=host;this.parent=parent;this.state=state;}
  /** Fixed column widths avoid GridLayout weight inflation when a description spans both columns. */
  private static final class FormGrid extends GridLayout {
    private final int columns;
    FormGrid(android.content.Context context,int columns){super(context);this.columns=columns;setColumnCount(columns);}
    @Override protected void onMeasure(int widthSpec,int heightSpec){
      int available=Math.max(0,View.MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight());
      for(int i=0;i<getChildCount();i++){
        View child=getChildAt(i);GridLayout.LayoutParams params=(GridLayout.LayoutParams)child.getLayoutParams();
        int span=(Integer)child.getTag(R.id.menuFields);
        params.width=Math.max(0,available*span/columns-params.leftMargin-params.rightMargin);
      }
      super.onMeasure(widthSpec,heightSpec);
    }
  }
  private FormGrid grid;
  private CollectionAvailabilityControls availabilityControls;
  private final Map<String,com.google.android.material.slider.Slider> sliders=new LinkedHashMap<>();
  private final Map<String,TextView> sliderLabels=new LinkedHashMap<>();
  void build(){
    switch(state.kind){
      case "item":
        switch(state.section){
          case "overview":
            hint(R.string.mp_canonical_hint);fields("name","slug","description","categoryId","status","displayOrder","available");
            hint(R.string.menu_food_hint);if(state.itemId==null)hint(R.string.mp_create_hint);break;
          case "pricing":
            hint(R.string.mp_pricing_hint);
            int n=0;for(JsonElement e:array(state.draft,"prices")){
              JsonObject price=e.getAsJsonObject();text("prices/"+n+"/amount",value(price,"name")+" price (AUD)",value(price,"amount"),true);n++;
            }
            if(n==0){grid=null;host.button(parent,R.string.menu_standard,"menu.standard",()->host.model.standardPrice());}
            hint(R.string.menu_price_hint);break;
          case "collections":
            hint(R.string.mp_membership_hint);
            for(JsonElement e:array(state.catalog.menu,"collections")){
              JsonObject collection=e.getAsJsonObject();String id=id(collection);boolean checked=false;
              for(JsonElement selected:array(state.draft,"collectionIds"))if(selected.getAsString().equals(id))checked=true;
              MaterialCheckBox box=new MaterialCheckBox(parent.getContext());box.setText(value(collection,"name"));
              box.setTag("menu.collection."+id);box.setChecked(checked);box.setSaveEnabled(false);addControl(box,false);
              box.setOnCheckedChangeListener((button,value)->host.model.membership(id,value));
            }hint(R.string.menu_membership_hint);break;
          default:break;
        }break;
      case "collection":
        if(state.section.equals("overview")){
          fields("name","slug","description","status","displayOrder","active");
          if(state.collectionId==null&&value(state.draft,"timezone").isEmpty())fields("timezone");
          hint(R.string.menu_availability_hint);
        }else if(state.section.equals("availability")){
          host.availabilitySummary(parent,state);
          heading(R.string.mp_broad_window);hint(R.string.mp_broad_hint);
          availabilityControls=new CollectionAvailabilityControls(host,parent,state.formRevision);
          heading(R.string.mp_cutoff);fields("dailyCutoffTime");
          grid=null;host.label(parent,host.getString(R.string.mp_cutoff_hint,value(host.model.collectionRow(),"restaurantTimezone")));
          heading(R.string.mp_collection_schedule_zone);fields("timezone");hint(R.string.mp_collection_zone_hint);
        }break;
      case "schedule":
        hint(R.string.menu_schedule_hint);fields("ruleType");
        if(value(state.draft,"ruleType").equals("WEEKLY"))fields("dayOfWeek");else fields("specificDate");
        fields("startTime","endTime","displayOrder","active");break;
      case "placement":hint(R.string.mp_category_hint);fields("categoryId","displayOrder");break;
      case "membership":hint(R.string.mp_collection_items_hint);fields("itemId","collectionCategoryId","displayOrder","priceOverrideMinor");hint(R.string.menu_membership_hint);break;
      case "choice":hint(R.string.mp_shared_warning);fields("name","code","displayOrder","active");break;
      case "newGroup":
        hint(R.string.menu_option_hint);fields("name","code","selectionType");
        if(value(state.draft,"selectionType").equals("MULTIPLE"))fields("maxSelections");
        fields("displayOrder");
        int index=0;for(JsonElement e:array(state.draft,"options")){
          JsonObject choice=e.getAsJsonObject();String prefix="options/"+index+"/";int position=index;
          grid=null;host.label(parent,"Choice "+(index+1));
          text(prefix+"name","Choice name",value(choice,"name"),false);
          text(prefix+"code","Choice code",value(choice,"code"),false);
          text(prefix+"amount","Extra price for this item (AUD)",value(choice,"amount"),true);
          grid=null;host.button(parent,R.string.menu_remove_choice,"menu.removeChoice."+index,()->host.model.removeChoice(position));index++;
        }host.button(parent,R.string.menu_add_choice,"menu.addChoice",()->host.model.addChoice());break;
      case "assignment":
        host.heading(parent,value(state.draft,"_groupName"));
        hint(R.string.menu_option_hint);fields("minSelections","maxSelections","displayOrder");
        int p=0;for(JsonElement e:array(state.draft,"prices")){
          JsonObject price=e.getAsJsonObject();text("prices/"+p+"/amount",value(price,"name")+" extra price (AUD)",value(price,"amount"),true);p++;
        }break;
      case "image":
        hint(R.string.menu_image_hint);host.buildImage(parent,state);fields("alt");heading(R.string.mp_photo_controls);
        slider("focusX",0,100,1,"%");photoButtons(R.string.mp_move_left,()->nudge("focusX",5,0,100),R.string.mp_move_right,()->nudge("focusX",-5,0,100));
        slider("focusY",0,100,1,"%");photoButtons(R.string.mp_move_up,()->nudge("focusY",5,0,100),R.string.mp_move_down,()->nudge("focusY",-5,0,100));
        slider("zoom",1,3,0,"×");photoButtons(R.string.mp_zoom_out,()->nudge("zoom",-.05f,1,3),R.string.mp_zoom_in,()->nudge("zoom",.05f,1,3));
        slider("rotation",-180,180,1,"°");photoButtons(R.string.mp_rotate_left,()->rotate(-90),R.string.mp_rotate_right,()->rotate(90));
        host.button(parent,R.string.mp_reset_photo,"menu.resetPhoto",()->{
          host.model.change("focusX","50");host.model.change("focusY","50");host.model.change("zoom","1");host.model.change("rotation","0");
        });hint(R.string.mp_photo_hint);break;
      default:break;
    }
  }
  private void hint(int text){grid=null;host.label(parent,host.getString(text));}
  private void heading(int text){grid=null;host.heading(parent,host.getString(text));}
  private void addControl(View view,boolean full){
    boolean two=host.twoColumns();
    if(grid==null){grid=new FormGrid(parent.getContext(),two?2:1);parent.addView(grid,new LinearLayout.LayoutParams(-1,-2));}
    GridLayout.LayoutParams params=new GridLayout.LayoutParams();
    int span=full&&two?2:1;view.setTag(R.id.menuFields,span);
    params.width=0;params.height=-2;params.columnSpec=GridLayout.spec(GridLayout.UNDEFINED,span,GridLayout.FILL);
    params.setMargins(0,host.dp(6),host.dp(two?12:0),host.dp(10));grid.addView(view,params);
  }
  private void photoButtons(int first,Runnable a,int second,Runnable b){
    LinearLayout row=new LinearLayout(parent.getContext());row.setOrientation(LinearLayout.HORIZONTAL);parent.addView(row);
    host.button(row,first,"menu.photo."+first,a);host.button(row,second,"menu.photo."+second,b);
    for(int i=0;i<row.getChildCount();i++)row.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
  }
  private void nudge(String key,float amount,float min,float max){
    try{float old=Float.parseFloat(value(host.model.current().draft,key));host.model.change(key,String.format(Locale.ROOT,key.equals("zoom")?"%.2f":"%.0f",Math.max(min,Math.min(max,old+amount))));}catch(NumberFormatException ignored){}
  }
  private void rotate(int amount){
    int next=Integer.parseInt(value(host.model.current().draft,"rotation"))+amount;
    if(next<-180)next+=360;if(next>180)next-=360;host.model.change("rotation",Integer.toString(next));
  }
  private void slider(String key,float min,float max,float step,String suffix){
    grid=null;TextView label=new TextView(parent.getContext());parent.addView(label);
    com.google.android.material.slider.Slider slider=new com.google.android.material.slider.Slider(parent.getContext());
    slider.setValueFrom(min);slider.setValueTo(max);slider.setStepSize(step);slider.setTag("menu.field."+key);
    slider.setContentDescription(host.getString(LABELS.get(key)));parent.addView(slider);
    sliders.put(key,slider);sliderLabels.put(key,label);
    slider.addOnChangeListener((control,value,user)->{if(user)host.model.change(key,String.format(Locale.ROOT,key.equals("zoom")?"%.2f":"%.0f",value));});
    render(state);
  }
  void render(RestaurantMenuState state){
    if(availabilityControls!=null)availabilityControls.render();
    for(Map.Entry<String,com.google.android.material.slider.Slider> entry:sliders.entrySet()){
      String key=entry.getKey();
      try{
        float value=Float.parseFloat(RestaurantMenuApi.value(state.draft,key));
        if(!entry.getValue().isPressed())entry.getValue().setValue(Math.max(entry.getValue().getValueFrom(),Math.min(entry.getValue().getValueTo(),value)));
        sliderLabels.get(key).setText(host.getString(R.string.mp_slider_value,host.getString(LABELS.get(key)),RestaurantMenuApi.value(state.draft,key)));
      }catch(NumberFormatException ignored){}
    }
    for(Map.Entry<String,TextInputLayout> entry:inputs.entrySet())entry.getValue().setError(state.errors.get(entry.getKey()));
  }
  private final Map<String,TextInputLayout> inputs=new LinkedHashMap<>();
  private void fields(String... keys){for(String key:keys)field(key);}
  private void field(String key){
    int label=Objects.requireNonNull(LABELS.get(key));
    String title=host.getString(label),value=value(state.draft,key);
    if(Arrays.asList("active","available").contains(key)){
      MaterialCheckBox box=new MaterialCheckBox(parent.getContext());box.setText(title);box.setTag("menu.field."+key);
      box.setChecked(Boolean.parseBoolean(value));box.setSaveEnabled(false);addControl(box,true);
      box.setOnCheckedChangeListener((b,c)->host.model.change(key,Boolean.toString(c)));return;
    }
    LinkedHashMap<String,String> choices=choices(key);
    if(choices!=null){
      LinearLayout group=new LinearLayout(parent.getContext());group.setOrientation(LinearLayout.VERTICAL);
      TextView caption=new TextView(parent.getContext());caption.setText(key.equals("minSelections")?host.getString(R.string.mp_selection_requirement):title);caption.setTextSize(12);group.addView(caption);
      Spinner spinner=new Spinner(parent.getContext());spinner.setTag("menu.field."+key);spinner.setContentDescription(title);spinner.setSaveEnabled(false);
      List<String> ids=new ArrayList<>(choices.keySet());
      if(!ids.contains(value)&&!value.isEmpty()){ids.add(0,value);choices.put(value,value);}
      List<String> labels=new ArrayList<>();for(String id:ids)labels.add(choices.get(id));
      spinner.setAdapter(new ArrayAdapter<>(parent.getContext(),android.R.layout.simple_spinner_dropdown_item,labels));
      spinner.setSelection(Math.max(0,ids.indexOf(value)));spinner.setBackgroundResource(R.drawable.menu_parity_dropdown);spinner.setPadding(host.dp(8),0,host.dp(36),0);group.addView(spinner,new LinearLayout.LayoutParams(-1,host.dp(48)));addControl(group,false);
      if(key.equals("itemId")&&state.draft.has("version"))spinner.setEnabled(false);
      spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
        public void onItemSelected(AdapterView<?> p,View view,int position,long id){
          if(host.model.current().formRevision!=state.formRevision||position>=ids.size())return;
          String selected=ids.get(position);
          if(!selected.equals(RestaurantMenuApi.value(host.model.current().draft,key)))host.model.change(key,selected);
        }
        public void onNothingSelected(AdapterView<?> p){}
      });return;
    }
    text(key,title,value,Arrays.asList("displayOrder","focusX","focusY","zoom","rotation","priceOverrideMinor","minSelections","maxSelections").contains(key));
  }
  private void text(String key,String title,String value,boolean number){
    TextInputLayout input=new TextInputLayout(parent.getContext());input.setHint(title);input.setTag("menu.input."+key);inputs.put(key,input);
    if(key.equals("slug")||key.equals("code"))input.setHelperText(host.getString(R.string.mp_slug_hint));
    if(key.equals("displayOrder"))input.setHelperText(host.getString(R.string.mp_order_hint));
    TextInputEditText edit=new TextInputEditText(input.getContext());edit.setTag("menu.field."+key);edit.setSaveEnabled(false);
    edit.setInputType(number?InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED:
        key.equals("description")?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE:InputType.TYPE_CLASS_TEXT);
    if(key.equals("description"))edit.setMinLines(3);
    edit.setText(value);input.addView(edit,new LinearLayout.LayoutParams(-1,-2));addControl(input,key.equals("description"));
    edit.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int c,int after){}
      public void onTextChanged(CharSequence s,int a,int before,int count){host.model.change(key,s.toString());host.updatePhotoFocus();}
      public void afterTextChanged(Editable e){}
    });
  }
  private LinkedHashMap<String,String> choices(String key){
    LinkedHashMap<String,String> result=new LinkedHashMap<>();
    switch(key){
      case "status":for(String status:STATUSES)result.put(status,status);break;
      case "selectionType":result.put("SINGLE",host.getString(R.string.menu_single));result.put("MULTIPLE",host.getString(R.string.menu_multiple));break;
      case "ruleType":result.put("WEEKLY",host.getString(R.string.menu_weekly));result.put("SPECIFIC_DATE",host.getString(R.string.menu_specific));break;
      case "dayOfWeek":
        String[] days=host.getResources().getStringArray(R.array.rs_weekdays);for(int i=0;i<days.length;i++)result.put(Integer.toString(i+1),days[i]);break;
      case "minSelections":
        String current=value(state.draft,"minSelections");result.put(current.equals("0")?"1":current,host.getString(R.string.mp_required));result.put("0",host.getString(R.string.mp_optional));break;
      case "categoryId":
        for(JsonElement e:array(state.catalog.menu,"categories")){
          String id=id(e.getAsJsonObject());boolean used=false;
          if(state.kind.equals("placement"))for(JsonElement p:array(host.model.collectionRow(),"categories"))if(value(p.getAsJsonObject().getAsJsonObject("data"),"categoryId").equals(id))used=true;
          if(!used||state.draft.has("version")&&id.equals(value(state.draft,key)))result.put(id,value(e.getAsJsonObject(),"name"));
        }break;
      case "itemId":
        for(JsonElement e:array(state.catalog.menu,"items")){
          String id=id(e.getAsJsonObject());boolean used=false;
          JsonObject row=host.model.collectionRow();
          if(row!=null)for(JsonElement m:array(row,"memberships"))if(id(m.getAsJsonObject()).equals(id))used=true;
          if(!used||state.draft.has("version")&&id.equals(value(state.draft,key)))result.put(id,value(e.getAsJsonObject(),"name"));
        }break;
      case "collectionCategoryId":
        result.put("",host.getString(R.string.menu_canonical));JsonObject row=host.model.collectionRow();
        if(row!=null)for(JsonElement e:array(row,"categories")){
          JsonObject placement=e.getAsJsonObject();result.put(id(placement),name(array(state.catalog.menu,"categories"),value(placement.getAsJsonObject("data"),"categoryId")));
        }break;
      default:return null;
    }return result;
  }
}
