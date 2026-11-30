package dev.techlabs.staffplatform.features.reservations;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import dev.techlabs.staffplatform.R;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class ReservationsFragment extends Fragment {
  private ReservationsViewModel vm;
  private View root;
  private DatePickerDialog dateDialog;
  private Dialog detailsDialog, confirmationDialog, infoDialog;
  private String dialogRowId;
  @Override public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle saved) {
    root=inflater.inflate(R.layout.fragment_reservations,parent,false);return root;
  }
  @Override public void onViewCreated(View view, Bundle saved) {
    vm=new ViewModelProvider(this,ReservationsViewModel.factory(requireActivity().getApplication())).get(ReservationsViewModel.class);
    view.findViewById(R.id.resRefresh).setOnClickListener(v->{
      ReservationsViewModel.State state=vm.state().getValue();
      if(state!=null && state.timezone==null)vm.initialize();else vm.load();
    });
    view.findViewById(R.id.resInfo).setOnClickListener(v->{
      infoDialog=new MaterialAlertDialogBuilder(requireContext()).setTitle("Booking updates")
          .setMessage("When enabled, SMS and email updates are queued independently. SMS requires a verified mobile number; email requires a valid address. Queued messages may be delayed or fail, so contact the guest directly when needed.")
          .setPositiveButton(android.R.string.ok,null).show();
    });
    view.findViewById(R.id.resDate).setOnClickListener(v->{
      ReservationsViewModel.State state=vm.state().getValue();if(state==null||state.date==null)return;
      LocalDate d=state.date;
      dateDialog=new DatePickerDialog(requireContext(),(picker,y,m,day)->vm.selectDate(LocalDate.of(y,m+1,day)),
          d.getYear(),d.getMonthValue()-1,d.getDayOfMonth());
      dateDialog.show();
    });
    GridLayout metrics=view.findViewById(R.id.resMetrics);
    metrics.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,oright,ob)->{
      int columns=(r-l)/getResources().getDisplayMetrics().density >= 540
          && getResources().getConfiguration().fontScale <= 1.2f ? 3 : 1;
      if(metrics.getColumnCount()!=columns) metrics.setColumnCount(columns);
    });
    vm.state().observe(getViewLifecycleOwner(),this::render);
  }
  private void metric(int id,String label,int value) {
    View card=root.findViewById(id);
    ((TextView)card.findViewById(R.id.tkMetricLabel)).setText(label);
    ((TextView)card.findViewById(R.id.tkMetricValue)).setText(Integer.toString(value));
    ((TextView)card.findViewById(R.id.tkMetricHint)).setText("Selected date");
    ((ImageView)card.findViewById(R.id.tkMetricIcon)).setImageResource(R.drawable.ic_reservations);
  }
  private String status(String value) { return value.replace('_',' '); }
  private void statusBadge(TextView badge, String status) {
    int background, foreground;
    if ("DECLINED".equals(status) || "NO_SHOW".equals(status)) {
      background=com.google.android.material.R.attr.colorErrorContainer;
      foreground=com.google.android.material.R.attr.colorOnErrorContainer;
    } else if ("CONFIRMED".equals(status) || "SEATED".equals(status)) {
      background=com.google.android.material.R.attr.colorPrimaryContainer;
      foreground=com.google.android.material.R.attr.colorOnPrimaryContainer;
    } else if ("REQUESTED".equals(status)) {
      background=com.google.android.material.R.attr.colorSecondaryContainer;
      foreground=com.google.android.material.R.attr.colorOnSecondaryContainer;
    } else {
      background=com.google.android.material.R.attr.colorSurfaceVariant;
      foreground=com.google.android.material.R.attr.colorOnSurfaceVariant;
    }
    android.util.TypedValue color=new android.util.TypedValue();
    requireContext().getTheme().resolveAttribute(background,color,true);
    badge.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color.data));
    requireContext().getTheme().resolveAttribute(foreground,color,true);
    badge.setTextColor(color.data);
  }
  private String contacts(Reservation row) {
    String phone=row.phone==null||row.phone.isEmpty()?"Phone: Not provided":
        "Phone: "+row.phone+" · "+(row.phoneVerified?"Verified":"Unverified");
    String email=row.email==null||row.email.isEmpty()?"Email: Not provided":"Email: "+row.email;
    return phone+"\n"+email;
  }
  private void render(ReservationsViewModel.State s) {
    if(root==null)return;
    boolean currentDialogRow=false;
    for(Reservation row:s.rows) if(row.id.equals(dialogRowId)) currentDialogRow=true;
    if(dialogRowId!=null && !currentDialogRow) { dismiss(detailsDialog);dismiss(confirmationDialog);dialogRowId=null; }
    if(s.blocked && !s.ready) { dismiss(detailsDialog);dismiss(confirmationDialog);dismiss(infoDialog); }
    ((TextView)root.findViewById(R.id.resDateLabel)).setText("Restaurant timezone: "+(s.timezone==null?"unavailable":s.timezone));
    ((Button)root.findViewById(R.id.resDate)).setText(s.date==null?"Select date":s.date.format(DateTimeFormatter.ofPattern("EEEE, d MMM uuuu",Locale.getDefault())));
    root.findViewById(R.id.resDate).setEnabled(s.timezone!=null && !s.writing);
    root.findViewById(R.id.resRefresh).setEnabled(!s.loading && !s.writing);
    root.findViewById(R.id.resProgress).setVisibility(s.loading||s.writing?View.VISIBLE:View.GONE);
    ((TextView)root.findViewById(R.id.resMessage)).setText(s.message);
    root.findViewById(R.id.resEmpty).setVisibility(s.ready && !s.loading && s.rows.isEmpty()?View.VISIBLE:View.GONE);
    root.findViewById(R.id.resMetrics).setVisibility(s.ready && !s.blocked ? View.VISIBLE : View.GONE);
    int requested=0,confirmed=0;
    for(Reservation row:s.rows) { if("REQUESTED".equals(row.status))requested++;if("CONFIRMED".equals(row.status))confirmed++; }
    metric(R.id.resMetricTotal,"Total bookings",s.rows.size());
    metric(R.id.resMetricRequested,"Requested",requested);
    metric(R.id.resMetricConfirmed,"Confirmed",confirmed);
    LinearLayout rows=root.findViewById(R.id.resRows);rows.removeAllViews();
    for(Reservation row:s.rows) {
      View card=getLayoutInflater().inflate(R.layout.item_reservation,rows,false);
      LocalDateTime when=LocalDateTime.parse(row.requestedAt);
      ((TextView)card.findViewById(R.id.resTime)).setText(when.format(DateTimeFormatter.ofPattern("h:mm a",Locale.getDefault())));
      ((TextView)card.findViewById(R.id.resTitle)).setText(row.customerName);
      ((TextView)card.findViewById(R.id.resParty)).setText(row.partySize+(row.partySize==1?" guest":" guests"));
      TextView badge=card.findViewById(R.id.resStatus);badge.setText(status(row.status));statusBadge(badge,row.status);
      ((TextView)card.findViewById(R.id.resContact)).setText(contacts(row));
      boolean guestNote=row.notes!=null&&!row.notes.isEmpty();
      card.findViewById(R.id.resGuestLabel).setVisibility(guestNote?View.VISIBLE:View.GONE);
      TextView guest=card.findViewById(R.id.resGuestNote);guest.setVisibility(guestNote?View.VISIBLE:View.GONE);guest.setText(row.notes);
      String hint=(row.staffNote!=null&&!row.staffNote.isEmpty()?"Staff note available":"");
      if(row.updatedBy!=null&&!row.updatedBy.isEmpty())hint+=(hint.isEmpty()?"":" · ")+"Last updated by "+row.updatedBy;
      ((TextView)card.findViewById(R.id.resStaffHint)).setText(hint);
      card.findViewById(R.id.resDetailsButton).setOnClickListener(v->showDetails(row));
      rows.addView(card);
    }
  }
  private void showDetails(Reservation row) {
    ReservationsViewModel.State state=vm.state().getValue();
    if(state==null || !state.rows.contains(row))return;
    dialogRowId=row.id;
    View content=getLayoutInflater().inflate(R.layout.dialog_reservation_details,null,false);
    LocalDateTime when=LocalDateTime.parse(row.requestedAt);
    ((TextView)content.findViewById(R.id.resDetailBooking)).setText(when.format(DateTimeFormatter.ofPattern("EEEE, d MMM uuuu · h:mm a",Locale.getDefault()))
        +"\n"+row.partySize+(row.partySize==1?" guest":" guests")+" · "+status(row.status));
    ((TextView)content.findViewById(R.id.resDetailContact)).setText(contacts(row));
    ((TextView)content.findViewById(R.id.resDetailGuestNote)).setText(row.notes==null||row.notes.isEmpty()?"None":row.notes);
    ((TextView)content.findViewById(R.id.resDetailReference)).setText("Reference: "+row.id+
        (row.updatedBy==null||row.updatedBy.isEmpty()?"":"\nLast updated by "+row.updatedBy));
    EditText note=content.findViewById(R.id.resNote);
    note.setText(state.notes.getOrDefault(row.id,row.staffNote==null?"":row.staffNote));
    note.setEnabled(!row.actions().isEmpty() && state.ready && !state.blocked && !state.loading && !state.writing);
    note.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence text,int start,int count,int after){}
      public void onTextChanged(CharSequence text,int start,int before,int count){vm.note(row.id,text.toString());}
      public void afterTextChanged(Editable text){}
    });
    LinearLayout actions=content.findViewById(R.id.resActions);
    for(String action:row.actions()) {
      MaterialButton button=new MaterialButton(requireContext(),null,com.google.android.material.R.attr.materialButtonOutlinedStyle);
      button.setText(status(action)); button.setEnabled(state.ready&&!state.loading&&!state.writing&&!state.blocked);
      button.setOnClickListener(v->{
        confirmationDialog=new MaterialAlertDialogBuilder(requireContext())
            .setTitle("Update reservation?")
            .setMessage("Change "+row.customerName+" to "+status(action)+"?")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Confirm",(dialog,which)->{ dismiss(detailsDialog);vm.update(row,action); }).show();
      });actions.addView(button);
    }
    detailsDialog=new MaterialAlertDialogBuilder(requireContext()).setTitle(row.customerName)
        .setView(content).setNegativeButton("Close",null).show();
  }
  private void dismiss(Dialog dialog) { if(dialog!=null && dialog.isShowing())dialog.dismiss(); }
  @Override public void onDestroyView(){
    dismiss(dateDialog);dismiss(detailsDialog);dismiss(confirmationDialog);dismiss(infoDialog);
    dateDialog=null;detailsDialog=null;confirmationDialog=null;infoDialog=null;dialogRowId=null;root=null;super.onDestroyView();
  }
}
