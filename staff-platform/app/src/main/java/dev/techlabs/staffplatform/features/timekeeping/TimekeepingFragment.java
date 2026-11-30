package dev.techlabs.staffplatform.features.timekeeping;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import dev.techlabs.staffplatform.R;
import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class TimekeepingFragment extends Fragment {
  private TimekeepingViewModel vm;
  private View root;
  private android.app.Dialog dialog, pickerDialog;
  @Override public View onCreateView(LayoutInflater inflater,ViewGroup parent,Bundle saved){
    root=inflater.inflate(R.layout.fragment_admin_timekeeping,parent,false);return root;
  }
  @Override public void onViewCreated(View view,Bundle saved){
    vm=new ViewModelProvider(this,TimekeepingViewModel.factory(requireActivity().getApplication())).get(TimekeepingViewModel.class);
    view.findViewById(R.id.tkRefresh).setOnClickListener(v->vm.refresh());
    view.findViewById(R.id.tkRetry).setOnClickListener(v->vm.resume());
    view.findViewById(R.id.tkEmployee).setOnClickListener(v->chooseEmployee());
    view.findViewById(R.id.tkClockIn).setOnClickListener(v->confirmClock("clock-in"));
    view.findViewById(R.id.tkClockOut).setOnClickListener(v->confirmClock("clock-out"));
    view.findViewById(R.id.tkManual).setOnClickListener(v->editEntry(null));
    view.findViewById(R.id.tkPrevious).setOnClickListener(v->vm.page(-1));
    view.findViewById(R.id.tkNext).setOnClickListener(v->vm.page(1));
    view.findViewById(R.id.tkDate).setOnClickListener(v->{
      TimekeepingViewModel.State state=vm.state().getValue();
      if(state==null||state.snapshot==null)return;
      LocalDate d=state.snapshot.date;
      DatePickerDialog picker=new DatePickerDialog(requireContext(),(p,y,m,day)->vm.selectDate(LocalDate.of(y,m+1,day)),
          d.getYear(),d.getMonthValue()-1,d.getDayOfMonth());
      dialog=picker;picker.show();
    });
    view.findViewById(R.id.tkContent).addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->responsive(r-l));
    vm.state().observe(getViewLifecycleOwner(),this::render);
  }
  private void chooseEmployee(){
    TimekeepingViewModel.State s=vm.state().getValue();if(s==null||s.snapshot==null)return;
    java.util.List<dev.techlabs.staffplatform.features.staffadmin.StaffAdminApi.Account> active=new java.util.ArrayList<>();
    for(dev.techlabs.staffplatform.features.staffadmin.StaffAdminApi.Account a:s.snapshot.accounts)if(a.enabled)active.add(a);
    if(active.isEmpty()){dialog=new MaterialAlertDialogBuilder(requireContext()).setMessage("No enabled employees available.").setPositiveButton("Close",null).create();dialog.show();return;}
    LinearLayout content=new LinearLayout(requireContext());content.setOrientation(LinearLayout.VERTICAL);
    int padding=(int)(16*getResources().getDisplayMetrics().density);content.setPadding(padding,0,padding,0);
    EditText search=new EditText(requireContext());search.setSingleLine(true);search.setHint("Search employees");
    ListView list=new ListView(requireContext());java.util.List<String> names=new java.util.ArrayList<>();
    for(dev.techlabs.staffplatform.features.staffadmin.StaffAdminApi.Account a:active)names.add(a.username);
    ArrayAdapter<String> adapter=new ArrayAdapter<>(requireContext(),android.R.layout.simple_list_item_1,names);
    list.setAdapter(adapter);content.addView(search);
    content.addView(list,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,(int)(280*getResources().getDisplayMetrics().density)));
    androidx.appcompat.app.AlertDialog chooser=new MaterialAlertDialogBuilder(requireContext()).setTitle("Select employee")
        .setView(content).setNegativeButton("Cancel",null).create();
    search.addTextChangedListener(new android.text.TextWatcher(){
      public void beforeTextChanged(CharSequence value,int start,int count,int after){}
      public void onTextChanged(CharSequence value,int start,int before,int count){adapter.getFilter().filter(value);}
      public void afterTextChanged(android.text.Editable value){}
    });
    list.setOnItemClickListener((parent,item,position,id)->{
      String chosen=adapter.getItem(position);
      for(dev.techlabs.staffplatform.features.staffadmin.StaffAdminApi.Account a:active)
        if(a.username.equals(chosen)){vm.selectEmployee(a.id,a.username);break;}
      chooser.dismiss();
    });
    dialog=chooser;chooser.show();
  }
  private void confirmClock(String operation){
    TimekeepingViewModel.State s=vm.state().getValue();if(s==null||s.selectedId==null)return;
    final String employee=s.selectedId;
    boolean clockIn="clock-in".equals(operation);
    dialog=new MaterialAlertDialogBuilder(requireContext()).setTitle(clockIn?"Clock in employee?":"Clock out employee?")
        .setMessage((clockIn?"Clock in ":"Clock out ")+s.selectedName+"?")
        .setPositiveButton(clockIn?"Confirm Clock In":"Confirm Clock Out",(d,w)->vm.mutate(operation,null,TimekeepingCommand.live(employee)))
        .setNegativeButton("Cancel",null).create();dialog.show();
  }
  private void editEntry(TimekeepingRepository.Shift shift){
    TimekeepingViewModel.State s=vm.state().getValue();if(s==null||s.snapshot==null||s.selectedId==null)return;
    String employee=s.selectedId,zone=s.snapshot.zone;
    View form=getLayoutInflater().inflate(R.layout.dialog_tk_entry,null,false);
    ((TextView)form.findViewById(R.id.tkEntryContext)).setText(s.selectedName+" · Restaurant timezone: "+zone
        +(shift==null?"":"\nLeave clock out blank to keep or reopen a shift."));
    EditText start=form.findViewById(R.id.tkEntryStart),end=form.findViewById(R.id.tkEntryEnd),reason=form.findViewById(R.id.tkEntryReason);
    if(shift!=null){start.setText(Instant.parse(shift.clockIn).atZone(ZoneId.of(zone)).toOffsetDateTime().toString());
      if(shift.clockOut!=null)end.setText(Instant.parse(shift.clockOut).atZone(ZoneId.of(zone)).toOffsetDateTime().toString());}
    form.findViewById(R.id.tkPickStart).setOnClickListener(v->pickDateTime(start,zone));
    form.findViewById(R.id.tkPickEnd).setOnClickListener(v->pickDateTime(end,zone));
    androidx.appcompat.app.AlertDialog editor=new MaterialAlertDialogBuilder(requireContext())
        .setTitle(shift==null?"Manual attendance entry":"Correct attendance").setView(form)
        .setPositiveButton("Save",null).setNegativeButton("Cancel",null).create();
    editor.setOnShowListener(x->editor.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
      try{
        com.google.gson.JsonObject body=TimekeepingCommand.entry(shift,employee,start.getText().toString(),end.getText().toString(),reason.getText().toString(),zone);
        if(vm.mutate(shift==null?"entries":"correct",shift==null?null:shift.id,body))editor.dismiss();
        else reason.setError("Attendance is not ready to update. Refresh and try again.");
      }catch(IllegalArgumentException error){reason.setError(error.getMessage());}
    }));
    dialog=editor;editor.show();
  }
  private void pickDateTime(EditText target,String zone){
    ZoneId restaurant=ZoneId.of(zone);ZonedDateTime initial;
    try{initial=OffsetDateTime.parse(target.getText().toString().trim()).atZoneSameInstant(restaurant);}
    catch(RuntimeException invalid){initial=ZonedDateTime.now(restaurant);}
    final ZonedDateTime selected=initial;
    DatePickerDialog date=new DatePickerDialog(requireContext(),(picker,year,month,day)->{
      android.app.TimePickerDialog timePicker=new android.app.TimePickerDialog(requireContext(),(time,hour,minute)->{
        LocalDateTime local=LocalDateTime.of(year,month+1,day,hour,minute);
        java.util.List<ZoneOffset> offsets=restaurant.getRules().getValidOffsets(local);
        if(offsets.isEmpty()){target.setError("This local time does not exist in "+zone+". Choose another time.");return;}
        if(offsets.size()==1){target.setText(local.atOffset(offsets.get(0)).toString());return;}
        String[] choices=new String[offsets.size()];
        for(int i=0;i<offsets.size();i++)choices[i]="UTC"+offsets.get(i).getId();
        pickerDialog=new MaterialAlertDialogBuilder(requireContext()).setTitle("Choose the daylight-saving offset")
            .setItems(choices,(d,index)->target.setText(local.atOffset(offsets.get(index)).toString()))
            .setNegativeButton("Cancel",null).create();pickerDialog.show();
      },selected.getHour(),selected.getMinute(),true);
      pickerDialog=timePicker;timePicker.show();
    },selected.getYear(),selected.getMonthValue()-1,selected.getDayOfMonth());
    pickerDialog=date;date.show();
  }
  private static String time(String value,String zone){
    return value==null?"—":DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm",Locale.getDefault())
        .withZone(ZoneId.of(zone)).format(Instant.parse(value));
  }
  private static String duration(BigDecimal seconds){
    return seconds==null?"—":seconds.divide(BigDecimal.valueOf(3600),2,RoundingMode.HALF_UP).toPlainString()+" h";
  }
  private void metric(int id,String label,String value,String hint){
    View card=root.findViewById(id);
    int icon=id==R.id.tkMetricClocked?R.drawable.tk_clock_in:id==R.id.tkMetricCompleted?R.drawable.tk_status_done:
        id==R.id.tkMetricHours?R.drawable.ic_reservations:R.drawable.tk_clock_out;
    ((ImageView)card.findViewById(R.id.tkMetricIcon)).setImageResource(icon);
    ((TextView)card.findViewById(R.id.tkMetricLabel)).setText(label);
    ((TextView)card.findViewById(R.id.tkMetricValue)).setText(value);
    ((TextView)card.findViewById(R.id.tkMetricHint)).setText(hint);
  }
  private void responsive(int width){
    if(root==null||width<=0)return;
    float dp=width/getResources().getDisplayMetrics().density;
    boolean wide=dp>=920 && getResources().getConfiguration().fontScale<=1.2f;
    GridLayout grid=root.findViewById(R.id.tkMetrics);
    int columns=dp>=720 && getResources().getConfiguration().fontScale<=1.2f?4:2;
    if(grid.getColumnCount()!=columns)grid.setColumnCount(columns);
    LinearLayout panels=root.findViewById(R.id.tkPanels);
    int orientation=wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL;
    if(panels.getOrientation()!=orientation){
      panels.setOrientation(orientation);
      View manage=root.findViewById(R.id.tkManagePanel),records=root.findViewById(R.id.tkRecordsPanel);
      LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(wide?0:ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,wide?0.9f:0);
      LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(wide?0:ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,wide?1.1f:0);
      int gap=(int)(16*getResources().getDisplayMetrics().density);
      if(wide)rp.setMarginStart(gap);else rp.topMargin=gap;
      manage.setLayoutParams(mp);records.setLayoutParams(rp);
    }
    LinearLayout actions=root.findViewById(R.id.tkClockActions);
    boolean stack=dp<380 || getResources().getConfiguration().fontScale>1.3f;
    int desired=stack?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL;
    if(actions.getOrientation()!=desired){
      actions.setOrientation(desired);
      for(int i=0;i<actions.getChildCount();i++){
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(stack?ViewGroup.LayoutParams.MATCH_PARENT:0,ViewGroup.LayoutParams.WRAP_CONTENT,stack?0:1);
        actions.getChildAt(i).setLayoutParams(params);
      }
    }
  }
  private void showDetails(TimekeepingRepository.Shift shift,String name,String zone){
    String description=name+"\nClock in: "+time(shift.clockIn,zone)+"\nClock out: "+time(shift.clockOut,zone)
        +"\n"+(shift.open?"Open shift":"Completed · "+duration(shift.workedSeconds));
    TimekeepingViewModel.State current=vm.state().getValue();
    boolean canCorrect=current!=null&&shift.staffUserId.equals(current.selectedId)&&current.selectedOpen!=null
        &&!current.busy&&!current.verifying&&shift.version!=null;
    MaterialAlertDialogBuilder details=new MaterialAlertDialogBuilder(requireContext()).setTitle(name)
        .setMessage(description+"\nRecord: "+shift.id+"\nTimezone: "+zone)
        .setPositiveButton("Close",null).setNeutralButton("Audit history",(d,w)->vm.showAudit(shift.id,0));
    if(canCorrect)details.setNegativeButton("Correct",(d,w)->editEntry(shift));
    dialog=details.create();dialog.show();
  }
  private void render(TimekeepingViewModel.State state){
    if(root==null)return;
    root.findViewById(R.id.tkProgress).setVisibility(state.loading||state.busy||state.verifying?View.VISIBLE:View.GONE);
    boolean idle=!state.loading&&!state.busy&&!state.verifying;
    root.findViewById(R.id.tkEmployee).setEnabled(idle&&state.snapshot!=null);
    root.findViewById(R.id.tkClockIn).setEnabled(idle&&Boolean.FALSE.equals(state.selectedOpen));
    root.findViewById(R.id.tkClockOut).setEnabled(idle&&Boolean.TRUE.equals(state.selectedOpen));
    root.findViewById(R.id.tkManual).setEnabled(idle&&state.selectedId!=null&&state.selectedOpen!=null);
    ((TextView)root.findViewById(R.id.tkEmployee)).setText(state.selectedName==null?"Select an employee":state.selectedName);
    ((TextView)root.findViewById(R.id.tkEmployeeStatus)).setText(state.selectedName==null?"Choose an employee to check their current status":
        state.verifying?"Checking current status…":state.selectedOpen==null?"Unable to verify status":
        state.selectedOpen?"Clocked in":"Clocked out");
    if(state.auditText!=null)showAudit(state);
    root.findViewById(R.id.tkRefresh).setEnabled(idle);
    TextView message=root.findViewById(R.id.tkMessage);
    message.setText(state.error);
    message.setVisibility(state.error.isEmpty()?View.GONE:View.VISIBLE);
    boolean success=state.error.startsWith("Attendance update saved");
    message.setTextColor(com.google.android.material.color.MaterialColors.getColor(root,
        success?com.google.android.material.R.attr.colorPrimary:com.google.android.material.R.attr.colorError));
    root.findViewById(R.id.tkRetry).setVisibility(!state.error.isEmpty()&&!success?View.VISIBLE:View.GONE);
    root.findViewById(R.id.tkRetry).setEnabled(idle);
    TimekeepingRepository.Snapshot s=state.snapshot;
    LinearLayout rows=root.findViewById(R.id.tkRows);rows.removeAllViews();
    root.findViewById(R.id.tkDate).setEnabled(s!=null&&idle);
    root.findViewById(R.id.tkPrevious).setEnabled(s!=null&&idle&&s.page>0);
    root.findViewById(R.id.tkNext).setEnabled(s!=null&&idle&&(long)(s.page+1)*s.size<s.count);
    root.findViewById(R.id.tkPagination).setVisibility(s!=null&&s.count>s.size?View.VISIBLE:View.GONE);
    if(s==null){
      ((TextView)root.findViewById(R.id.tkSummary)).setText(state.loading?"Loading attendance…":"Select a date to view attendance.");
      metric(R.id.tkMetricClocked,"CLOCKED IN","—","Open in period");
      metric(R.id.tkMetricCompleted,"COMPLETED SHIFTS","—","Selected date");
      metric(R.id.tkMetricHours,"RECORDED HOURS","—","Completed shifts");
      metric(R.id.tkMetricOpen,"OPEN SHIFTS","—","Selected date");
      return;
    }
    ((TextView)root.findViewById(R.id.tkDateLabel)).setText("Restaurant timezone · "+s.zone);
    ((Button)root.findViewById(R.id.tkDate)).setText(s.date.format(DateTimeFormatter.ofPattern("dd MMM yyyy",Locale.getDefault())));
    ((TextView)root.findViewById(R.id.tkPage)).setText("Page "+(s.page+1));
    ((TextView)root.findViewById(R.id.tkSummary)).setText("Shifts intersecting "+s.date+" · Completed hours exclude open shifts");
    metric(R.id.tkMetricClocked,"CLOCKED IN",String.valueOf(s.open),"Open in selected period");
    metric(R.id.tkMetricCompleted,"COMPLETED SHIFTS",String.valueOf(s.count-s.open),"Selected period");
    metric(R.id.tkMetricHours,"RECORDED HOURS",duration(s.seconds),"Full completed shifts");
    metric(R.id.tkMetricOpen,"OPEN SHIFTS",String.valueOf(s.open),"Same open-shift count");
    if(s.shifts.isEmpty())rows.addView(getLayoutInflater().inflate(R.layout.item_tk_empty,rows,false));
    for(TimekeepingRepository.Shift shift:s.shifts){
      String name=s.staff.getOrDefault(shift.staffUserId,shift.staffUserId);
      View card=getLayoutInflater().inflate(R.layout.item_tk_shift,rows,false);
      card.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
        LinearLayout actions=v.findViewById(R.id.tkShiftActions);
        boolean stack=(r-l)/getResources().getDisplayMetrics().density<360
            ||getResources().getConfiguration().fontScale>1.3f;
        int direction=stack?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL;
        if(actions.getOrientation()!=direction){
          actions.setOrientation(direction);
          for(int i=0;i<actions.getChildCount();i++)actions.getChildAt(i).setLayoutParams(
              new LinearLayout.LayoutParams(stack?ViewGroup.LayoutParams.MATCH_PARENT:ViewGroup.LayoutParams.WRAP_CONTENT,
                  ViewGroup.LayoutParams.WRAP_CONTENT));
        }
      });
      ((TextView)card.findViewById(R.id.tkShiftName)).setText(name);
      TextView badge=card.findViewById(R.id.tkShiftStatus);
      badge.setText(shift.open?"CLOCKED IN":"COMPLETED");
      badge.setCompoundDrawablesRelativeWithIntrinsicBounds(shift.open?R.drawable.tk_status_open:R.drawable.tk_status_done,0,0,0);
      badge.setCompoundDrawablePadding((int)(4*getResources().getDisplayMetrics().density));
      ((TextView)card.findViewById(R.id.tkShiftTimes)).setText("Clock in: "+time(shift.clockIn,s.zone)
          +"\nClock out: "+time(shift.clockOut,s.zone)+"\nDuration: "+(shift.open?"In progress":duration(shift.workedSeconds)));
      card.setOnClickListener(v->showDetails(shift,name,s.zone));
      card.findViewById(R.id.tkShiftDetails).setOnClickListener(v->showDetails(shift,name,s.zone));
      View correct=card.findViewById(R.id.tkShiftCorrect);
      correct.setEnabled(idle&&shift.staffUserId.equals(state.selectedId)&&state.selectedOpen!=null&&shift.version!=null);
      correct.setOnClickListener(v->editEntry(shift));
      card.findViewById(R.id.tkShiftAudit).setEnabled(idle);
      card.findViewById(R.id.tkShiftAudit).setOnClickListener(v->vm.showAudit(shift.id,0));
      rows.addView(card);
    }
  }
  private void showAudit(TimekeepingViewModel.State state){
    com.google.gson.JsonObject audit=com.google.gson.JsonParser.parseString(state.auditText).getAsJsonObject();
    String id=state.auditId;int page=state.auditPage;String zone=state.snapshot==null?"UTC":state.snapshot.zone;
    StringBuilder text=new StringBuilder();
    for(com.google.gson.JsonElement element:audit.getAsJsonArray("entries")){
      com.google.gson.JsonObject item=element.getAsJsonObject();
      text.append(item.get("action").getAsString().replace('_',' ')).append("\n");
      text.append(time(item.get("occurredAt").getAsString(),zone)).append("\n");
      String actor=item.get("actorId").getAsString();
      text.append("Administrator: ").append(state.snapshot==null?actor:state.snapshot.staff.getOrDefault(actor,actor)).append("\n");
      appendAuditValues(text,"Previous",item.get("previousValues"),zone);
      appendAuditValues(text,"Updated",item.get("newValues"),zone);
      if(item.has("reason")&&!item.get("reason").isJsonNull())text.append("Reason: ").append(item.get("reason").getAsString()).append("\n");
      text.append("\n");
    }
    if(text.length()==0)text.append("No audit events.");
    long total=audit.get("totalElements").getAsLong();
    MaterialAlertDialogBuilder history=new MaterialAlertDialogBuilder(requireContext()).setTitle("Audit history")
        .setMessage(text.toString()).setPositiveButton("Close",null);
    if(page>0)history.setNegativeButton("Previous",(d,w)->vm.showAudit(id,page-1));
    if((long)(page+1)*25<total)history.setNeutralButton("Next",(d,w)->vm.showAudit(id,page+1));
    vm.auditHandled();dialog=history.create();dialog.show();
  }
  private static void appendAuditValues(StringBuilder text,String label,com.google.gson.JsonElement value,String zone){
    if(value==null||value.isJsonNull()||!value.isJsonObject())return;
    com.google.gson.JsonObject object=value.getAsJsonObject();
    text.append(label).append(":\n");
    if(object.has("clockIn")&&!object.get("clockIn").isJsonNull())text.append("  In: ").append(time(object.get("clockIn").getAsString(),zone)).append("\n");
    text.append("  Out: ").append(object.has("clockOut")&&!object.get("clockOut").isJsonNull()?time(object.get("clockOut").getAsString(),zone):"Open").append("\n");
  }
  @Override public void onResume(){super.onResume();if(vm!=null)vm.resume();}
  @Override public void onDestroyView(){if(pickerDialog!=null)pickerDialog.dismiss();pickerDialog=null;if(dialog!=null)dialog.dismiss();dialog=null;root=null;super.onDestroyView();}
}
