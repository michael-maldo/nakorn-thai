package dev.techlabs.staffplatform.features.restaurantmenu;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.*;
import com.google.gson.*;
import dev.techlabs.staffplatform.R;
import java.util.*;
import java.util.function.Consumer;
import static dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuApi.*;

/** Same column order as React. Recycles compact table rows or labelled narrow rows. */
final class MenuCatalogAdapter extends androidx.recyclerview.widget.ListAdapter<MenuCatalogAdapter.Row,MenuCatalogAdapter.Holder> {
  static final class Row {
    final String id; final List<String> cells; final boolean collection;
    Row(String id,List<String> cells,boolean collection){this.id=id;this.cells=Collections.unmodifiableList(cells);this.collection=collection;}
    @Override public boolean equals(Object other){return other instanceof Row&&id.equals(((Row)other).id)&&collection==((Row)other).collection&&cells.equals(((Row)other).cells);}
    @Override public int hashCode(){return Objects.hash(id,cells);}
  }
  private final Consumer<String> select;
  private final Context context;
  private boolean wide,collections;
  MenuCatalogAdapter(Context context,Consumer<String> select){
    super(new DiffUtil.ItemCallback<Row>(){
      public boolean areItemsTheSame(@NonNull Row a,@NonNull Row b){return a.id.equals(b.id);}
      public boolean areContentsTheSame(@NonNull Row a,@NonNull Row b){return a.equals(b);}
    });this.context=context;this.select=select;setHasStableIds(true);
  }
  void mode(boolean wide,boolean collections){
    if(this.wide==wide&&this.collections==collections)return;
    boolean widthChanged=this.wide!=wide;this.wide=wide;this.collections=collections;
    if(widthChanged&&getItemCount()>0)notifyItemRangeChanged(0,getItemCount());
  }
  static String availability(JsonObject result){
    switch(value(result,"reason")){
      case "AVAILABLE":return "Available now";case "NOT_PUBLISHED":return "Not published";case "INACTIVE":return "Inactive";
      case "NOT_STARTED":return "Not started";case "ENDED":return "Ended";case "OUTSIDE_SCHEDULE":return "Outside collection schedule";
      case "INVALID_TIMEZONE":return "Check schedule timezone";case "RESTAURANT_CLOSED":return "Restaurant closed";case "AFTER_CUTOFF":return "Daily cutoff reached";
      default:return result==null?"Not evaluated":Boolean.parseBoolean(value(result,"available"))?"Available now":"Unavailable";
    }
  }
  List<Row> rows(RestaurantMenuState state){
    List<Row> result=new ArrayList<>();
    for(JsonElement e:state.visible()){
      JsonObject raw=e.getAsJsonObject(),data=collections?raw.getAsJsonObject("collection").getAsJsonObject("data"):raw;
      String id=id(collections?raw.getAsJsonObject("collection"):raw);List<String> cells=new ArrayList<>();
      cells.add(value(data,"name")+"\n"+value(data,"slug"));
      if(collections){
        cells.add(value(data,"status"));cells.add(context.getString(Boolean.parseBoolean(value(data,"active"))?R.string.mp_active:R.string.mp_inactive));
        cells.add(availability(raw.getAsJsonObject("orderingAvailability")));cells.add(Integer.toString(array(raw,"memberships").size()));
        cells.add((value(data,"dailyCutoffTime").isEmpty()?context.getString(R.string.mp_no_cutoff):"Before "+value(data,"dailyCutoffTime")+"\n"+value(raw,"restaurantTimezone"))
            +"\n"+context.getResources().getQuantityString(R.plurals.mp_rules_count,array(raw,"schedules").size(),array(raw,"schedules").size()));cells.add(value(data,"displayOrder"));
      }else{
        cells.add(name(array(state.catalog.menu,"categories"),value(data,"categoryId")));
        List<String> prices=new ArrayList<>();
        for(JsonElement p:array(data,"prices"))prices.add(value(p.getAsJsonObject(),"name")+" · "+dollars(p.getAsJsonObject().get("amount")));
        cells.add(prices.isEmpty()?context.getString(R.string.menu_no_price):String.join("\n",prices));
        cells.add(value(data,"status"));cells.add(context.getString(Boolean.parseBoolean(value(data,"available"))?R.string.menu_enabled:R.string.menu_unavailable));
        List<String> names=new ArrayList<>();for(JsonElement c:array(data,"collectionIds"))names.add(name(array(state.catalog.menu,"collections"),c.getAsString()));
        cells.add(names.isEmpty()?context.getString(R.string.menu_none):String.join(", ",names));
      }
      result.add(new Row(id,cells,collections));
    }
    return result;
  }
  String[] headers(boolean collections){
    int[] ids=collections?new int[]{R.string.mp_collection_column,R.string.mp_status_column,R.string.mp_active,R.string.mp_available_column,R.string.menu_items,R.string.mp_timing_column,R.string.mp_order_column}
        :new int[]{R.string.mp_item_column,R.string.mp_category_column,R.string.mp_price_column,R.string.mp_status_column,R.string.mp_availability,R.string.menu_collections};
    String[] titles=new String[ids.length];for(int i=0;i<ids.length;i++)titles[i]=context.getString(ids[i]);return titles;
  }
  float[] weights(boolean collections){return collections?new float[]{2.2f,1,0.8f,1.5f,0.5f,1.8f,0.5f}:new float[]{2.1f,1,1.5f,1,1,1.6f};}
  private int dp(int value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
  void header(LinearLayout container){
    container.removeAllViews();container.setVisibility(wide?View.VISIBLE:View.GONE);
    String[] titles=headers(collections);float[] widths=weights(collections);
    for(int i=0;i<titles.length;i++){
      TextView text=new TextView(context);text.setText(titles[i]);text.setTextSize(11);text.setTypeface(null,Typeface.BOLD);
      text.setTextColor(context.getColor(R.color.menu_muted));text.setPadding(dp(10),0,dp(8),0);
      container.addView(text,new LinearLayout.LayoutParams(0,-2,widths[i]));
    }
  }
  @Override public long getItemId(int position){UUID id=UUID.fromString(getItem(position).id);return id.getMostSignificantBits()^id.getLeastSignificantBits();}
  @Override public int getItemViewType(int position){return (wide?2:0)+(getItem(position).collection?1:0);}
  @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent,int type){
    LinearLayout row=new LinearLayout(context);row.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));row.setOrientation((type&2)!=0?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
    row.setPadding(0,dp(8),0,dp(8));row.setMinimumHeight(dp(64));row.setClickable(true);row.setFocusable(true);
    android.util.TypedValue ripple=new android.util.TypedValue();
    context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,ripple,true);row.setBackgroundResource(ripple.resourceId);
    return new Holder(row);
  }
  @Override public void onBindViewHolder(@NonNull Holder holder,int position){
    Row row=getItem(position);LinearLayout box=(LinearLayout)holder.itemView;box.removeAllViews();
    box.setTag("menu.row."+row.id);box.setContentDescription(String.join(", ",row.cells));
    // A pending DiffUtil update may still bind rows from the other tab.
    String[] titles=headers(row.collection);float[] widths=weights(row.collection);
    for(int i=0;i<row.cells.size();i++){
      TextView text=new TextView(context);text.setText(row.cells.get(i));text.setTextSize(i==0?14:12);
      text.setTextColor(context.getColor(i==0?R.color.menu_accent:R.color.menu_ink));text.setPadding(dp(10),dp(4),dp(8),dp(4));
      if(i==0){
        text.setId(R.id.menuRowText);int split=row.cells.get(i).indexOf('\n');
        android.text.SpannableString styled=new android.text.SpannableString(row.cells.get(i));
        if(split>=0){styled.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),0,split,0);styled.setSpan(new android.text.style.UnderlineSpan(),0,split,0);styled.setSpan(new android.text.style.RelativeSizeSpan(11f/14f),split+1,styled.length(),0);styled.setSpan(new android.text.style.ForegroundColorSpan(context.getColor(R.color.menu_muted)),split+1,styled.length(),0);}
        text.setText(styled);
      }
      if(wide)box.addView(text,new LinearLayout.LayoutParams(0,-2,widths[i]));
      else if(i==0)box.addView(text,new LinearLayout.LayoutParams(-1,-2));
      else{
        LinearLayout line=new LinearLayout(context);TextView label=new TextView(context);label.setText(titles[i]);
        label.setTextSize(11);label.setTextColor(context.getColor(R.color.menu_muted));label.setPadding(dp(10),dp(4),0,dp(4));
        line.addView(label,new LinearLayout.LayoutParams(dp(108),-2));line.addView(text,new LinearLayout.LayoutParams(0,-2,1));box.addView(line);
      }
      if(i==(row.collection?1:3)){
        GradientDrawable badge=new GradientDrawable();badge.setCornerRadius(dp(6));
        badge.setColor(context.getColor(row.cells.get(i).equals("PUBLISHED")?R.color.menu_success:R.color.menu_canvas));text.setBackground(badge);
      }
    }
    box.setOnClickListener(v->select.accept(row.id));
  }
  static final class Holder extends RecyclerView.ViewHolder{Holder(View view){super(view);}}
}
