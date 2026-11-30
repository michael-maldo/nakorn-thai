package dev.techlabs.staffplatform.features.restaurantmenu;

import android.app.*;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import dev.techlabs.staffplatform.R;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Same-screen presentation; dates, offsets and dirty state belong to the retained ViewModel. */
public final class CollectionAvailabilityControls {
  private final RestaurantMenuFragment host;
  private final LinearLayout parent;
  private final int revision;
  private final Map<String,Row> rows=new LinkedHashMap<>();
  private final TextView summary;
  private boolean rendering;
  private static final class Row {
    MaterialCheckBox enabled;
    LinearLayout controls;
    MaterialButton date,time;
    RadioGroup offsets;
    TextView error;
    String offsetChoices="";
  }
  CollectionAvailabilityControls(RestaurantMenuFragment host,LinearLayout parent,int revision){
    this.host=host;this.parent=parent;this.revision=revision;
    CollectionAvailabilityDates dates=host.model.availabilityDates();
    host.label(parent,host.getString(R.string.mp_date_zone,dates.timezone.isEmpty()?host.getString(R.string.mp_date_zone_unknown):dates.timezone));
    host.label(parent,host.getString(R.string.mp_date_semantics));
    add("startsAt",R.string.mp_set_start);add("endsAt",R.string.mp_set_end);
    summary=new TextView(parent.getContext());summary.setTag("menu.availability.period");
    summary.setPadding(0,host.dp(8),0,host.dp(12));parent.addView(summary);
    render();
  }
  private void add(String field,int title){
    Row row=new Row();rows.put(field,row);
    row.enabled=new MaterialCheckBox(parent.getContext());row.enabled.setText(title);
    row.enabled.setTag("menu.field."+field);row.enabled.setSaveEnabled(false);parent.addView(row.enabled);
    row.controls=new LinearLayout(parent.getContext());row.controls.setOrientation(LinearLayout.VERTICAL);
    parent.addView(row.controls,new LinearLayout.LayoutParams(-1,-2));
    row.date=new MaterialButton(parent.getContext());row.time=new MaterialButton(parent.getContext());
    row.date.setTag("menu.date."+field);row.time.setTag("menu.time."+field);
    row.date.setSaveEnabled(false);row.time.setSaveEnabled(false);
    row.controls.addView(row.date,new LinearLayout.LayoutParams(-1,-2));
    row.controls.addView(row.time,new LinearLayout.LayoutParams(-1,-2));
    row.offsets=new RadioGroup(parent.getContext());row.controls.addView(row.offsets);
    row.error=new TextView(parent.getContext());row.error.setTag("menu.dateError."+field);
    row.error.setTextColor(parent.getContext().getColor(R.color.menu_error_ink));
    row.error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);row.controls.addView(row.error);
    row.enabled.setOnCheckedChangeListener((button,checked)->{if(!rendering)host.model.availabilityEnabled(field,checked,revision);});
    row.date.setOnClickListener(v->pick(field,false));row.time.setOnClickListener(v->pick(field,true));
    row.offsets.setOnCheckedChangeListener((group,id)->{
      if(rendering||id==-1)return;
      View selected=group.findViewById(id);
      if(selected!=null)host.model.availabilityOffset(field,ZoneOffset.of((String)selected.getTag()),revision);
    });
  }
  void render(){
    CollectionAvailabilityDates dates=host.model.availabilityDates();if(dates==null)return;
    rendering=true;
    Map<String,String> errors=dates.errors();
    for(Map.Entry<String,Row> e:rows.entrySet()){
      String field=e.getKey();Row row=e.getValue();CollectionAvailabilityDates.Boundary b=dates.get(field);
      row.enabled.setChecked(b.enabled);row.controls.setVisibility(b.enabled?View.VISIBLE:View.GONE);
      String label=host.getString(field.equals("startsAt")?R.string.mp_start:R.string.mp_end);
      row.date.setText(host.getString(R.string.mp_date_button,label,b.local==null?host.getString(R.string.mp_choose_date):b.local.toLocalDate().format(DateTimeFormatter.ofPattern("EEE, d MMM uuuu",Locale.getDefault()))));
      row.time.setText(host.getString(R.string.mp_time_button,label,b.local==null?host.getString(R.string.mp_choose_time):b.local.toLocalTime().toString()));
      // Missing backend timezone never falls back to the device zone.
      row.date.setVisibility(b.local==null?View.GONE:View.VISIBLE);row.time.setVisibility(b.local==null?View.GONE:View.VISIBLE);
      List<ZoneOffset> offsets=b.offsets(dates.zone);String signature=offsets.size()>1?offsets.toString():"";
      if(!signature.equals(row.offsetChoices)){
        row.offsets.removeAllViews();row.offsetChoices=signature;
        if(offsets.size()>1)for(int i=0;i<offsets.size();i++){
          ZoneOffset offset=offsets.get(i);RadioButton choice=new RadioButton(parent.getContext());
          choice.setId(View.generateViewId());choice.setSaveEnabled(false);choice.setTag(offset.toString());
          choice.setMinHeight(host.dp(48));
          choice.setText(host.getString(i==0?R.string.mp_first_occurrence:R.string.mp_second_occurrence,offset.toString()));
          row.offsets.addView(choice);
        }
      }
      row.offsets.clearCheck();
      for(int i=0;i<row.offsets.getChildCount();i++){
        RadioButton choice=(RadioButton)row.offsets.getChildAt(i);
        if(b.offset!=null&&b.offset.toString().equals(choice.getTag()))row.offsets.check(choice.getId());
      }
      row.offsets.setVisibility(offsets.size()>1?View.VISIBLE:View.GONE);
      String error=errors.get(field);row.error.setText(error);row.error.setVisibility(error==null?View.GONE:View.VISIBLE);
    }
    if(!errors.isEmpty())summary.setText(R.string.mp_date_unresolved);
    else{
      String start=describe(dates.get("startsAt")),end=describe(dates.get("endsAt"));
      summary.setText(!dates.get("startsAt").enabled&&!dates.get("endsAt").enabled
          ?host.getString(R.string.mp_date_unrestricted)
          :host.getString(R.string.mp_date_period,start,end));
    }
    rendering=false;
  }
  private String describe(CollectionAvailabilityDates.Boundary b){
    if(!b.enabled)return host.getString(R.string.mp_date_unset);
    return b.local.format(DateTimeFormatter.ofPattern("d MMM uuuu",Locale.getDefault()))+" "+b.local.toLocalTime()+" (UTC"+b.offset+")";
  }
  private void pick(String field,boolean time){
    if(host.getChildFragmentManager().isStateSaved()||host.getChildFragmentManager().findFragmentByTag("menu.availability.picker")!=null)return;
    CollectionAvailabilityDates dates=host.model.availabilityDates();
    if(dates==null||dates.get(field).local==null)return;
    Bundle args=new Bundle();args.putString("field",field);args.putBoolean("time",time);args.putInt("revision",revision);
    args.putString("local",dates.get(field).local.toString());
    Picker picker=new Picker();picker.setArguments(args);picker.show(host.getChildFragmentManager(),"menu.availability.picker");
  }
  /** FragmentManager restores the native picker itself across Activity recreation. */
  public static final class Picker extends DialogFragment {
    @NonNull @Override public Dialog onCreateDialog(Bundle saved){
      RestaurantMenuFragment host=(RestaurantMenuFragment)requireParentFragment();
      Bundle args=requireArguments();String field=args.getString("field");int revision=args.getInt("revision");
      LocalDateTime local=LocalDateTime.parse(args.getString("local"));
      if(args.getBoolean("time"))
        return new TimePickerDialog(requireContext(),(picker,hour,minute)->host.model.availabilityTime(field,hour,minute,revision),
            local.getHour(),local.getMinute(),true);
      // DatePicker milliseconds are deliberately not converted through any device timezone.
      return new DatePickerDialog(requireContext(),(picker,year,month,day)->host.model.availabilityDate(field,LocalDate.of(year,month+1,day),revision),
          local.getYear(),local.getMonthValue()-1,local.getDayOfMonth());
    }
  }
}
