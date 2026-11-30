package dev.techlabs.staffplatform.features.restaurantscheduling;

import android.app.Dialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.fragment.app.*;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import dev.techlabs.staffplatform.*;
import dev.techlabs.staffplatform.databinding.FragmentRestaurantSchedulingBinding;
import dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard;
import java.time.*;
import java.time.format.*;
import java.util.*;

/** Presentation only; all mutations use the session-bound repository through the ViewModel. */
public final class RestaurantSchedulingFragment extends Fragment implements UnsavedNavigationGuard {
  private FragmentRestaurantSchedulingBinding binding;
  private RestaurantSchedulingViewModel model;
  private HolidayViewModel holidays;
  private boolean renderingHoliday;
  private boolean rendering;
  private OnBackPressedCallback back;
  private RestaurantSchedulingApi.Snapshot rendered;
  @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle saved) {
    binding = FragmentRestaurantSchedulingBinding.inflate(inflater, container, false); return binding.getRoot();
  }
  @Override public void onViewCreated(@NonNull View view, Bundle saved) {
    model = new ViewModelProvider(this, RestaurantSchedulingViewModel.factory(requireActivity().getApplication()))
        .get(RestaurantSchedulingViewModel.class);
    holidays = new ViewModelProvider(this, HolidayViewModel.factory(requireActivity().getApplication()))
        .get(HolidayViewModel.class);
    setupHolidays();
    watch(binding.scheduleTimezone, model::timezone);
    watch(binding.scheduleOpens, v -> model.change("opens", v));
    watch(binding.scheduleCloses, v -> model.change("closes", v));
    watch(binding.scheduleOrder, v -> model.change("order", v));
    watch(binding.scheduleDate, v -> model.change("date", v));
    watch(binding.scheduleReason, v -> model.change("reason", v));
    binding.scheduleDay.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
      public void onItemSelected(AdapterView<?> parent, View row, int position, long id) {
        if (!rendering) model.change("day", Integer.toString(position + 1));
      }
      public void onNothingSelected(AdapterView<?> parent) { }
    });
    binding.scheduleActive.setOnCheckedChangeListener((button, checked) -> {
      if (!rendering) model.change("active", Boolean.toString(checked));
    });
    binding.scheduleZoneHeader.setOnClickListener(v -> model.toggleSection(0));
    binding.scheduleHoursHeader.setOnClickListener(v -> model.toggleSection(1));
    binding.scheduleDatesHeader.setOnClickListener(v -> model.toggleSection(2));
    binding.scheduleReload.setOnClickListener(v -> {
      if (model.current().dirty || holidays.current().dirty) confirm("reload", null, null, 0); else { model.load(); holidays.load(); }
    });
    binding.scheduleSaveZone.setOnClickListener(v -> confirm("timezone", null, null, 0));
    binding.scheduleAddWindow.setOnClickListener(v -> { model.editWindow(null); showEditor(); });
    binding.scheduleAddDate.setOnClickListener(v -> { model.editClosure(null); showEditor(); });
    binding.scheduleSaveEntry.setOnClickListener(v -> model.saveEditor());
    binding.scheduleCancelEntry.setOnClickListener(v -> model.cancelEditor());
    binding.schedulePickOpen.setOnClickListener(v -> picker("opens"));
    binding.schedulePickClose.setOnClickListener(v -> picker("closes"));
    binding.schedulePickDate.setOnClickListener(v -> picker("date"));
    back = new OnBackPressedCallback(false) {
      @Override public void handleOnBackPressed() {
        if (model.current().busy || holidays.current().busy) busy(); else confirm("back", null, null, 0);
      }
    };
    requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), back);
    model.state().observe(getViewLifecycleOwner(), this::render);
    holidays.state().observe(getViewLifecycleOwner(), this::renderHolidays);
  }
  private void setupHolidays() {
    var card = binding.holidayCard;
    card.holidayHeader.setOnClickListener(v -> holidays.toggle());
    card.holidayReload.setOnClickListener(v -> holidays.load());
    card.holidayAdd.setOnClickListener(v -> holidays.edit(null));
    card.holidaySave.setOnClickListener(v -> holidays.save());
    card.holidayCancel.setOnClickListener(v -> {
      if (holidays.current().dirty) confirm("cancelHoliday", null, null, 0); else holidays.discard();
    });
    card.holidayStart.setOnClickListener(v -> holidayPicker("holidayStart", "start"));
    card.holidayEnd.setOnClickListener(v -> holidayPicker("holidayEnd", "end"));
    watch(card.holidayName, value -> { if (!renderingHoliday) holidays.change("name", value); });
    watch(card.holidayNotes, value -> { if (!renderingHoliday) holidays.change("notes", value); });
    watch(card.holidaySurcharge, value -> { if (!renderingHoliday) holidays.change("surcharge", value); });
    card.holidayActive.setOnCheckedChangeListener((button, checked) -> {
      if (!renderingHoliday) holidays.change("active", Boolean.toString(checked));
    });
    card.holidayRecurrence.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
      public void onItemSelected(AdapterView<?> parent, View row, int position, long id) {
        if (!renderingHoliday) holidays.change("recurrence", position == 0 ? "ONE_TIME" : "ANNUAL");
      }
      public void onNothingSelected(AdapterView<?> parent) { }
    });
  }
  private void updateBack() {
    if (back == null || model == null || holidays == null) return;
    var s = model.current(); var h = holidays.current();
    back.setEnabled(s != null && h != null && (s.busy || s.dirty || h.busy || h.dirty));
  }
  private void holidayPicker(String field, String key) {
    if (model.current().schedule == null) {
      Toast.makeText(requireContext(), "Load the restaurant timezone before choosing a date.", Toast.LENGTH_SHORT).show();
      return;
    }
    if (getChildFragmentManager().isStateSaved() || getChildFragmentManager().findFragmentByTag("schedule.picker") != null) return;
    Bundle args = new Bundle(); args.putString("field", field); args.putString("value", holidays.current().draft.get(key));
    Picker dialog = new Picker(); dialog.setArguments(args); dialog.show(getChildFragmentManager(), "schedule.picker");
  }
  private String holidayDate(String value) {
    try { return LocalDate.parse(value).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)); }
    catch (RuntimeException invalid) { return ""; }
  }
  private void renderHolidays(HolidayViewModel.State s) {
    if (binding == null) return;
    renderingHoliday = true;
    var card = binding.holidayCard;
    section(card.holidayHeader, card.holidayBody, s.expanded);
    card.holidayProgress.setVisibility(s.busy ? View.VISIBLE : View.GONE);
    card.holidayMessage.setText(s.message);
    card.holidayReload.setEnabled(s.authorized && !s.busy);
    boolean enabled = s.authorized && !s.busy && !s.reloadRequired && s.holidays != null;
    card.holidayAdd.setEnabled(enabled && !s.editing);
    card.holidayRows.removeAllViews();
    if (s.holidays != null && s.holidays.isEmpty()) label(card.holidayRows, getString(R.string.holiday_empty));
    if (s.holidays != null) for (HolidayRepository.Holiday holiday : s.holidays) {
      DateTimeFormatter format = DateTimeFormatter.ofPattern(
          holiday.recurrence.equals("ANNUAL") ? "d MMMM" : "d MMMM uuuu", Locale.getDefault());
      String dates = holiday.start.format(format);
      if (!holiday.start.equals(holiday.end)) dates += " – " + holiday.end.format(format);
      String summary = holiday.name + "\n" + dates + "  ·  "
          + (holiday.recurrence.equals("ANNUAL") ? "Annually recurring" : "One-time") + "  ·  "
          + getString(holiday.active ? R.string.rs_active : R.string.rs_inactive) + "  ·  "
          + getString(R.string.holiday_surcharge_summary, holiday.surchargePercentage.toPlainString());
      scheduleRow(card.holidayRows, summary, holiday.id,
          () -> holidays.edit(holiday), () -> confirm("deleteHoliday", holiday.name, holiday.id, holiday.version));
    }
    enabled(card.holidayRows, enabled && !s.editing);
    card.holidayEditor.setVisibility(s.editing ? View.VISIBLE : View.GONE);
    card.holidayEditorTitle.setText(s.draft.containsKey("id") ? R.string.holiday_edit : R.string.holiday_add);
    text(card.holidayName, s.draft.getOrDefault("name", ""));
    text(card.holidayNotes, s.draft.getOrDefault("notes", ""));
    text(card.holidaySurcharge, s.draft.getOrDefault("surcharge", "0.00"));
    String start = holidayDate(s.draft.getOrDefault("start", ""));
    String end = holidayDate(s.draft.getOrDefault("end", ""));
    card.holidayStart.setText(start.isEmpty() ? getString(R.string.holiday_start) : getString(R.string.holiday_start_value, start));
    card.holidayEnd.setText(end.isEmpty() ? getString(R.string.holiday_end) : getString(R.string.holiday_end_value, end));
    card.holidayRecurrence.setSelection("ANNUAL".equals(s.draft.get("recurrence")) ? 1 : 0);
    card.holidayActive.setChecked(Boolean.parseBoolean(s.draft.getOrDefault("active", "true")));
    enabled(card.holidayEditor, s.authorized && !s.busy && !s.reloadRequired);
    card.holidaySave.setEnabled(enabled && s.valid && s.dirty);
    card.holidayCancel.setEnabled(!s.busy);
    boolean invalidPercentage = false;
    if (s.editing) try { HolidayRepository.percentage(s.draft.get("surcharge")); }
    catch (IllegalArgumentException invalid) { invalidPercentage = true; }
    card.holidayValidation.setText(invalidPercentage ? getString(R.string.holiday_surcharge_invalid)
        : s.editing && s.dirty && !s.valid ? getString(R.string.holiday_validation) : "");
    updateBack(); renderingHoliday = false;
  }
  private void watch(EditText edit, java.util.function.Consumer<String> change) {
    edit.addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence s,int start,int count,int after) { }
      public void onTextChanged(CharSequence s,int start,int before,int count) {
        if (!rendering) change.accept(s.toString());
      }
      public void afterTextChanged(Editable s) { }
    });
  }
  private void text(EditText edit, String value) {
    if (!edit.getText().toString().equals(value)) edit.setText(value);
  }
  private void section(MaterialButton header, View body, boolean expanded) {
    body.setVisibility(expanded ? View.VISIBLE : View.GONE);
    header.setIconResource(expanded ? R.drawable.ic_expand_more : R.drawable.ic_chevron_right);
  }
  private void render(RestaurantSchedulingState s) {
    if (binding == null) return;
    rendering = true;
    boolean editable = s.authorized && !s.busy && !s.reloadRequired && s.schedule != null;
    binding.scheduleProgress.setVisibility(s.busy ? View.VISIBLE : View.GONE);
    binding.scheduleMessage.setText(s.message);
    binding.scheduleDirty.setVisibility(s.dirty ? View.VISIBLE : View.GONE);
    binding.scheduleReload.setEnabled(s.authorized && !s.busy);
    text(binding.scheduleTimezone, s.timezone);
    binding.scheduleTimezone.setEnabled(editable);
    binding.scheduleConfiguredZone.setText(getString(R.string.rs_zone_current, s.schedule == null ? "—" : s.schedule.timezone));
    binding.scheduleSaveZone.setEnabled(editable && !s.timezone.equals(s.schedule.timezone) && ZoneId.getAvailableZoneIds().contains(s.timezone) && s.editor == null);
    binding.scheduleAddWindow.setEnabled(editable && s.editor == null);
    binding.scheduleAddDate.setEnabled(editable && s.editor == null);
    section(binding.scheduleZoneHeader, binding.scheduleZoneBody, s.expanded.contains(0));
    section(binding.scheduleHoursHeader, binding.scheduleHoursBody, s.expanded.contains(1));
    section(binding.scheduleDatesHeader, binding.scheduleDatesBody, s.expanded.contains(2));
    if (rendered != s.schedule) { rendered = s.schedule; rows(s); }
    enabled(binding.scheduleWindows, editable && s.editor == null);
    enabled(binding.scheduleClosures, editable && s.editor == null);
    binding.scheduleEditor.setVisibility(s.editor == null ? View.GONE : View.VISIBLE);
    boolean window = "window".equals(s.editor);
    binding.scheduleEditorTitle.setText(window ? R.string.rs_editor_window : R.string.rs_editor_date);
    binding.scheduleWindowFields.setVisibility(window ? View.VISIBLE : View.GONE);
    binding.scheduleClosureFields.setVisibility(window ? View.GONE : View.VISIBLE);
    text(binding.scheduleOpens, s.draft.getOrDefault("opens", ""));
    text(binding.scheduleCloses, s.draft.getOrDefault("closes", ""));
    text(binding.scheduleOrder, s.draft.getOrDefault("order", ""));
    text(binding.scheduleDate, s.draft.getOrDefault("date", ""));
    text(binding.scheduleReason, s.draft.getOrDefault("reason", ""));
    binding.scheduleDay.setSelection(Integer.parseInt(s.draft.getOrDefault("day", "1")) - 1);
    binding.scheduleActive.setChecked(Boolean.parseBoolean(s.draft.getOrDefault("active", "false")));
    enabled(binding.scheduleEditor, editable);
    binding.scheduleCancelEntry.setEnabled(!s.busy);
    updateBack();
    rendering = false;
  }
  private void enabled(View view, boolean enabled) {
    view.setEnabled(enabled);
    if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++)
      enabled(((ViewGroup)view).getChildAt(i), enabled);
  }
  private TextView label(LinearLayout parent, String value) {
    TextView text = new TextView(requireContext()); text.setText(value); text.setTextSize(16);
    int pad = Math.round(12 * getResources().getDisplayMetrics().density);
    text.setPadding(0,pad,0,pad); parent.addView(text); return text;
  }
  private void action(LinearLayout parent, int title, String tag, Runnable click) {
    MaterialButton button = new MaterialButton(requireContext()); button.setText(title);
    button.setTag(tag); button.setOnClickListener(v -> click.run()); parent.addView(button);
  }
  private void rows(RestaurantSchedulingState s) {
    binding.scheduleWindows.removeAllViews(); binding.scheduleClosures.removeAllViews();
    if (s.schedule == null) return;
    String[] days = getResources().getStringArray(R.array.rs_weekdays);
    DateTimeFormatter minutes = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault());
    DateTimeFormatter seconds = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.getDefault());
    if (s.schedule.hours.isEmpty()) {
      TextView empty = label(binding.scheduleWindows, "No opening hours configured\nAdd an opening window to define when the restaurant accepts bookings.");
      empty.setTextSize(14);
    }
    for (int day = 1; day <= 7; day++) {
      TextView heading = label(binding.scheduleWindows, days[day - 1]);
      heading.setTextSize(16); heading.setTypeface(null, android.graphics.Typeface.BOLD);
      boolean any = false;
      for (RestaurantSchedulingApi.Window w : s.schedule.hours) {
        if (w.dayOfWeek != day) continue;
        any = true;
        DateTimeFormatter openFormat = w.opensAt.getSecond() == 0 ? minutes : seconds;
        DateTimeFormatter closeFormat = w.closesAt.getSecond() == 0 ? minutes : seconds;
        String summary = w.opensAt.format(openFormat) + " – " + w.closesAt.format(closeFormat)
            + (w.overnight() ? " (next day)" : "") + "  ·  "
            + getString(w.active ? R.string.rs_active : R.string.rs_inactive);
        scheduleRow(binding.scheduleWindows, summary, w.id,
            () -> { model.editWindow(w); showEditor(); },
            () -> confirm("deleteWindow", summary, w.id, w.version));
      }
      if (!any) {
        TextView closed = label(binding.scheduleWindows, "Closed"); closed.setTextSize(14);
      }
      if (day < 7) {
        View divider = new View(requireContext());
        divider.setBackgroundColor(0x3379787A);
        binding.scheduleWindows.addView(divider, new LinearLayout.LayoutParams(-1, Math.max(1, Math.round(getResources().getDisplayMetrics().density))));
      }
    }
    if (s.schedule.closedDates.isEmpty()) label(binding.scheduleClosures, getString(R.string.rs_empty_dates));
    for (RestaurantSchedulingApi.Closure c : s.schedule.closedDates) {
      String summary = getString(R.string.rs_closure_summary, c.closedDate.toString(), c.reason);
      scheduleRow(binding.scheduleClosures, summary, c.id,
          () -> { model.editClosure(c); showEditor(); },
          () -> confirm("deleteClosure", summary, c.id, c.version));
    }
  }
  private void scheduleRow(LinearLayout parent, String summary, String id, Runnable edit, Runnable remove) {
    View row = getLayoutInflater().inflate(R.layout.item_restaurant_window, parent, false);
    ((TextView) row.findViewById(R.id.windowSummary)).setText(summary);
    View editButton = row.findViewById(R.id.windowEdit);
    View removeButton = row.findViewById(R.id.windowRemove);
    editButton.setTag("schedule.edit." + id); removeButton.setTag("schedule.remove." + id);
    editButton.setContentDescription(getString(R.string.rs_edit) + " " + summary);
    removeButton.setContentDescription(getString(R.string.rs_remove) + " " + summary);
    editButton.setOnClickListener(v -> edit.run()); removeButton.setOnClickListener(v -> remove.run());
    parent.addView(row);
  }
  private void showEditor() {
    binding.scheduleEditor.post(() -> {
      if (binding != null) binding.scheduleScroll.smoothScrollTo(0, binding.scheduleEditor.getTop());
    });
  }
  private void busy() { Toast.makeText(requireContext(), R.string.rs_busy, Toast.LENGTH_SHORT).show(); }
  @Override public boolean confirmNavigation(String destination) {
    if (model.current().busy || holidays.current().busy) { busy(); return true; }
    if (!model.current().dirty && !holidays.current().dirty) return false;
    confirm("navigate", destination, null, 0); return true;
  }
  private void confirm(String action, String destination, String id, long version) {
    if (getChildFragmentManager().isStateSaved() || getChildFragmentManager().findFragmentByTag("schedule.confirm") != null) return;
    Bundle args = new Bundle(); args.putString("action", action); args.putString("destination", destination);
    args.putString("id", id); args.putLong("version", version);
    Confirmation dialog = new Confirmation(); dialog.setArguments(args);
    dialog.show(getChildFragmentManager(), "schedule.confirm");
  }
  private void confirmed(Bundle args) {
    if (!model.current().authorized || model.current().busy || holidays.current().busy) return;
    String action = args.getString("action", "");
    if (action.equals("timezone")) { model.saveTimezone(); return; }
    if (action.equals("deleteHoliday")) { holidays.remove(args.getString("id"), args.getLong("version")); return; }
    if (action.startsWith("delete")) {
      model.remove(action.equals("deleteWindow"), args.getString("id"), args.getLong("version")); return;
    }
    if (action.equals("cancelHoliday")) { holidays.discard(); return; }
    model.discard(); holidays.discard();
    if (action.equals("reload")) { model.load(); holidays.load(); }
    if (action.equals("navigate")) new ViewModelProvider(requireActivity()).get(MainViewModel.class)
        .selectNavigation(args.getString("destination"));
    if (action.equals("back")) { back.setEnabled(false); requireActivity().getOnBackPressedDispatcher().onBackPressed(); }
  }
  public static final class Confirmation extends DialogFragment {
    @NonNull @Override public Dialog onCreateDialog(Bundle saved) {
      String action = requireArguments().getString("action", "");
      boolean zone = action.equals("timezone"), remove = action.startsWith("delete");
      return new MaterialAlertDialogBuilder(requireContext())
          .setTitle(zone ? R.string.rs_confirm_zone : remove ? R.string.rs_confirm_delete : R.string.rs_discard)
          .setMessage(zone ? getString(R.string.rs_confirm_zone_message) : remove
              ? getString(R.string.rs_confirm_delete_message) + "\n" + requireArguments().getString("destination", "")
              : getString(R.string.rs_discard_message))
          .setNegativeButton(R.string.rs_stay, null)
          .setPositiveButton(zone ? R.string.rs_zone_save : remove ? R.string.rs_remove : R.string.rs_discard_action,
              (dialog, which) -> {
                Fragment parent = getParentFragment();
                if (parent instanceof RestaurantSchedulingFragment) ((RestaurantSchedulingFragment)parent).confirmed(requireArguments());
              }).create();
    }
  }
  private void picker(String field) {
    if (getChildFragmentManager().isStateSaved() || getChildFragmentManager().findFragmentByTag("schedule.picker") != null) return;
    Bundle args = new Bundle(); args.putString("field", field); args.putString("value", model.current().draft.get(field));
    Picker dialog = new Picker(); dialog.setArguments(args); dialog.show(getChildFragmentManager(), "schedule.picker");
  }
  public static final class Picker extends DialogFragment {
    private void selected(String value) {
      Fragment parent = getParentFragment();
      if (parent instanceof RestaurantSchedulingFragment)
        if (requireArguments().getString("field").startsWith("holiday"))
          ((RestaurantSchedulingFragment)parent).holidays.change(requireArguments().getString("field").equals("holidayStart") ? "start" : "end", value);
        else ((RestaurantSchedulingFragment)parent).model.change(requireArguments().getString("field"), value);
    }
    @NonNull @Override public Dialog onCreateDialog(Bundle saved) {
      String field = requireArguments().getString("field"), value = requireArguments().getString("value", "");
      if ("date".equals(field) || "holidayStart".equals(field) || "holidayEnd".equals(field)) {
        // No device-local date is substituted for a restaurant-local date. Initial picker date is
        // obtained in the configured restaurant timezone, with explicit selection before saving.
        RestaurantSchedulingFragment parent = (RestaurantSchedulingFragment)requireParentFragment();
        LocalDate date = LocalDate.now(ZoneId.of(parent.model.current().schedule.timezone));
        try { date = LocalDate.parse(value); } catch (DateTimeException ignored) { }
        return new DatePickerDialog(requireContext(), (picker,y,m,d) -> selected(LocalDate.of(y,m+1,d).toString()),
            date.getYear(), date.getMonthValue()-1, date.getDayOfMonth());
      }
      LocalTime time = LocalTime.MIDNIGHT;
      try { time = LocalTime.parse(value); } catch (DateTimeException ignored) { }
      int seconds = time.getSecond();
      return new TimePickerDialog(requireContext(), (picker,h,m) -> selected(LocalTime.of(h,m,seconds).toString()),
          time.getHour(), time.getMinute(), true);
    }
  }
  @Override public void onDestroyView() { binding = null; rendered = null; super.onDestroyView(); }
}
