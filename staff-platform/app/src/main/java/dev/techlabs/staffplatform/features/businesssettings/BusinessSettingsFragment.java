package dev.techlabs.staffplatform.features.businesssettings;

import android.app.Dialog;
import android.os.Bundle;
import android.text.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.fragment.app.*;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.*;
import dev.techlabs.staffplatform.*;
import dev.techlabs.staffplatform.databinding.FragmentBusinessSettingsBinding;
import dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard;
import java.util.*;

public final class BusinessSettingsFragment extends Fragment implements UnsavedNavigationGuard {
  private FragmentBusinessSettingsBinding binding;
  private BusinessSettingsViewModel model;
  private boolean rendering;
  private final Map<String, TextInputLayout> textInputs = new LinkedHashMap<>();
  private final Map<String, MaterialCheckBox> checkboxes = new LinkedHashMap<>();
  private final List<View> headers = new ArrayList<>(), bodies = new ArrayList<>();
  private final List<ImageView> chevrons = new ArrayList<>();
  private OnBackPressedCallback back;
  private static final int[] LABELS = {R.string.bs_businesswebsiteurl, R.string.bs_orderingenabled, R.string.bs_reservationsenabled, R.string.bs_orderphonerequired, R.string.bs_reservationphonerequired, R.string.bs_ordersms, R.string.bs_orderemail, R.string.bs_stafforderemail, R.string.bs_stafforderemailaddress, R.string.bs_reservationsms, R.string.bs_reservationemail, R.string.bs_staffreservationemail, R.string.bs_staffreservationemailaddress, R.string.bs_paypalenabled, R.string.bs_payidenabled, R.string.bs_payatrestaurantenabled};

  @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle saved) {
    binding = FragmentBusinessSettingsBinding.inflate(inflater, container, false);
    return binding.getRoot();
  }
  @Override public void onViewCreated(@NonNull View view, Bundle saved) {
    model = new ViewModelProvider(this, BusinessSettingsViewModel.factory(requireActivity().getApplication()))
        .get(BusinessSettingsViewModel.class);
    buildSections();
    binding.businessSave.setOnClickListener(v -> {
      if (model.needsSaveConfirmation()) showDialog("save", null);
      else model.save();
    });
    binding.businessCancel.setOnClickListener(v -> model.cancel());
    binding.businessReload.setOnClickListener(v -> {
      if (model.current().dirty) showDialog("reload", null);
      else model.load();
    });
    back = new OnBackPressedCallback(false) {
      @Override public void handleOnBackPressed() {
        if (model.current().loading || model.current().saving) {
          Toast.makeText(requireContext(), R.string.bs_busy, Toast.LENGTH_SHORT).show(); return;
        }
        showDialog("back", null);
      }
    };
    requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), back);
    model.state().observe(getViewLifecycleOwner(), this::render);
  }
  private void buildSections() {
    String[] titles = getResources().getStringArray(R.array.bs_section_titles);
    String[] descriptions = getResources().getStringArray(R.array.bs_section_descriptions);
    LayoutInflater inflater = getLayoutInflater();
    for (int section = 0; section < BusinessSettingsApi.GROUPS.length; section++) {
      View row = inflater.inflate(R.layout.item_business_section, binding.businessSections, false);
      View header = row.findViewById(R.id.businessSectionHeader);
      header.setTag("business.section." + section);
      TextView title = row.findViewById(R.id.businessSectionTitle);
      title.setText(titles[section]);
      ((TextView) row.findViewById(R.id.businessSectionDescription)).setText(descriptions[section]);
      androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
      LinearLayout body = row.findViewById(R.id.businessSectionBody);
      headers.add(header); bodies.add(body); chevrons.add(row.findViewById(R.id.businessSectionChevron));
      final int index = section;
      header.setOnClickListener(v -> model.toggleSection(index));
      for (String field : BusinessSettingsApi.GROUPS[section]) {
        int label = LABELS[BusinessSettingsApi.KEYS.indexOf(field)];
        if (BusinessSettingsApi.text(field)) {
          TextInputLayout input = (TextInputLayout) inflater.inflate(R.layout.item_business_text, body, false);
          TextInputEditText edit = (TextInputEditText) input.getEditText();
          input.setHint(label);
          edit.setTag(field);
          edit.setInputType(InputType.TYPE_CLASS_TEXT | (field.equals("businessWebsiteUrl")
              ? InputType.TYPE_TEXT_VARIATION_URI : InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS));
          if (field.equals("businessWebsiteUrl")) input.setHelperText(getString(R.string.bs_website_help));
          edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
              if (!rendering) model.change(field, s.toString());
            }
            public void afterTextChanged(Editable e) {}
          });
          textInputs.put(field, input); body.addView(input);
        } else {
          MaterialCheckBox check = (MaterialCheckBox) inflater.inflate(R.layout.item_business_checkbox, body, false);
          check.setText(label); check.setTag(field);
          check.setOnCheckedChangeListener((button, checked) -> {
            if (!rendering) model.change(field, Boolean.toString(checked));
          });
          checkboxes.put(field, check); body.addView(check);
        }
      }
      binding.businessSections.addView(row);
    }
  }
  private void render(BusinessSettingsState state) {
    if (binding == null) return;
    rendering = true;
    boolean editable = state.authorized && !state.loading && !state.saving && !state.fields.isEmpty();
    for (Map.Entry<String, TextInputLayout> entry : textInputs.entrySet()) {
      String field = entry.getKey(), value = state.fields.getOrDefault(field, "");
      TextInputLayout input = entry.getValue();
      if (!input.getEditText().getText().toString().equals(value)) input.getEditText().setText(value);
      input.setEnabled(editable); input.setError(state.errors.get(field));
    }
    for (Map.Entry<String, MaterialCheckBox> entry : checkboxes.entrySet()) {
      entry.getValue().setChecked("true".equals(state.fields.get(entry.getKey())));
      entry.getValue().setEnabled(editable);
      entry.getValue().setError(state.errors.get(entry.getKey()));
    }
    String[] titles = getResources().getStringArray(R.array.bs_section_titles);
    for (int i = 0; i < bodies.size(); i++) {
      boolean open = state.expanded.contains(i);
      bodies.get(i).setVisibility(open ? View.VISIBLE : View.GONE);
      chevrons.get(i).setImageResource(open ? R.drawable.ic_expand_more : R.drawable.ic_chevron_right);
      headers.get(i).setContentDescription(getString(open ? R.string.bs_collapse : R.string.bs_expand, titles[i]));
      androidx.core.view.ViewCompat.setStateDescription(headers.get(i),
          getString(open ? R.string.bs_section_expanded : R.string.bs_section_collapsed));
    }
    binding.businessProgress.setVisibility(state.loading || state.saving ? View.VISIBLE : View.INVISIBLE);
    StringBuilder feedback = new StringBuilder(state.message == null ? "" : state.message);
    // Keep checkbox validation visible even while its section is collapsed.
    for (Map.Entry<String, String> error : state.errors.entrySet())
      if (!BusinessSettingsApi.text(error.getKey())) feedback.append("\n").append(error.getValue());
    binding.businessMessage.setText(feedback.toString().trim());
    binding.businessDirty.setVisibility(state.dirty ? View.VISIBLE : View.GONE);
    binding.businessSave.setEnabled(state.canSave);
    binding.businessSave.setText(state.saving ? R.string.bs_saving : R.string.bs_save);
    binding.businessCancel.setEnabled(editable && state.dirty);
    binding.businessReload.setEnabled(state.authorized && !state.loading && !state.saving);
    back.setEnabled(state.dirty || state.loading || state.saving);
    rendering = false;
  }
  @Override public boolean confirmNavigation(String destination) {
    BusinessSettingsState state = model.current();
    if (state.loading || state.saving) {
      Toast.makeText(requireContext(), R.string.bs_busy, Toast.LENGTH_SHORT).show(); return true;
    }
    if (!state.dirty) return false;
    showDialog("navigate", destination); return true;
  }
  private void showDialog(String action, String destination) {
    if (getChildFragmentManager().findFragmentByTag("business.confirm") != null
        || getChildFragmentManager().isStateSaved()) return;
    Bundle args = new Bundle(); args.putString("action", action); args.putString("destination", destination);
    Confirmation dialog = new Confirmation(); dialog.setArguments(args);
    dialog.show(getChildFragmentManager(), "business.confirm");
  }
  private void confirmed(String action, String destination) {
    if (!model.current().authorized) return;
    if ("save".equals(action)) { model.save(); return; }
    model.cancel();
    if ("reload".equals(action)) model.load();
    if ("navigate".equals(action))
      new ViewModelProvider(requireActivity()).get(MainViewModel.class).selectNavigation(destination);
    if ("back".equals(action)) {
      back.setEnabled(false);
      requireActivity().getOnBackPressedDispatcher().onBackPressed();
    }
  }
  /** DialogFragment retains its intent through Activity recreation without capturing old Views. */
  public static final class Confirmation extends DialogFragment {
    @NonNull @Override public Dialog onCreateDialog(Bundle state) {
      boolean save = "save".equals(requireArguments().getString("action"));
      return new MaterialAlertDialogBuilder(requireContext())
          .setTitle(save ? R.string.bs_confirm_save : R.string.bs_discard_title)
          .setMessage(save ? R.string.bs_confirm_message : R.string.bs_discard_message)
          .setNegativeButton(R.string.bs_stay, null)
          .setPositiveButton(save ? R.string.bs_save : R.string.bs_discard, (dialog, which) -> {
            Fragment parent = getParentFragment();
            if (parent instanceof BusinessSettingsFragment)
              ((BusinessSettingsFragment) parent).confirmed(requireArguments().getString("action"),
                  requireArguments().getString("destination"));
          }).create();
    }
  }
  @Override public void onDestroyView() {
    binding = null; textInputs.clear(); checkboxes.clear(); headers.clear(); bodies.clear(); chevrons.clear();
    super.onDestroyView();
  }
}
