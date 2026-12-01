package dev.techlabs.staffplatform.features.testimonials;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.databinding.FragmentTestimonialsBinding;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

public final class TestimonialFragment extends Fragment {
    private static final int[] COUNTS = {3, 6, 9};
    private FragmentTestimonialsBinding binding;
    private TestimonialViewModel model;
    private long settingsVersion = -1;
    private int savedDraft;
    private AlertDialog dialog;

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle state) {
        binding = FragmentTestimonialsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override public void onViewCreated(@NonNull View view, Bundle state) {
        model = new ViewModelProvider(this).get(TestimonialViewModel.class);
        savedDraft = model.savedDraft;
        spinner(binding.testimonialMaximum, new String[]{"3", "6", "9"});
        spinner(binding.testimonialOrder, new String[]{"Newest selected first", "Rotate daily"});
        binding.testimonialRefresh.setOnClickListener(v -> model.refresh());
        binding.testimonialPreview.setOnClickListener(v -> previewCollection());
        binding.testimonialSaveSettings.setOnClickListener(v -> saveSettings());
        binding.testimonialOpenForm.setOnClickListener(v -> {
            binding.testimonialForm.setVisibility(View.VISIBLE);
            binding.testimonialWording.requestFocus();
        });
        binding.testimonialCreate.setOnClickListener(v -> create());
        model.changes().observe(getViewLifecycleOwner(), ignored -> render());
    }

    @Override public void onResume() {
        super.onResume();
        model.refresh();
    }

    private void render() {
        boolean allowed = model.allowed();
        boolean ready = allowed && model.workspace != null;
        if (!allowed) dismissDialog();
        binding.testimonialWorkspace.setVisibility(ready ? View.VISIBLE : View.GONE);
        binding.testimonialRefresh.setEnabled(allowed && !model.busy);
        binding.testimonialMessage.setText(!allowed ? "Administrator access is required."
                : model.error != null ? model.error : model.busy ? "Working…" : "");
        if (savedDraft != model.savedDraft) {
            savedDraft = model.savedDraft;
            clearForm();
        }
        binding.testimonialEntries.removeAllViews();
        if (!ready) {
            settingsVersion = -1;
            return;
        }
        JsonObject settings = model.workspace.getAsJsonObject("settings");
        long version = settings.get("version").getAsLong();
        if (version != settingsVersion) {
            settingsVersion = version;
            binding.testimonialEnabled.setChecked(settings.get("enabled").getAsBoolean());
            binding.testimonialMaximum.setSelection((settings.get("maximum").getAsInt() - 3) / 3);
            binding.testimonialOrder.setSelection(text(settings, "ordering").equals("ROTATE") ? 1 : 0);
        }
        binding.testimonialSaveSettings.setEnabled(!model.busy);
        binding.testimonialPreview.setEnabled(!model.busy);
        binding.testimonialCreate.setEnabled(!model.busy);
        JsonArray entries = model.workspace.getAsJsonArray("entries");
        if (entries.isEmpty()) binding.testimonialEntries.addView(label("No customer testimonials recorded."));
        for (JsonElement item : entries) addEntry(item.getAsJsonObject());
    }

    private void addEntry(JsonObject item) {
        String name = text(item, "displayName");
        String id = text(item, "id");
        String permission = text(item, "permissionStatus");
        boolean eligible = permission.equals("ELIGIBLE");
        boolean selected = item.get("selected").getAsBoolean();
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.VERTICAL);
        TextView title = label(name);
        title.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        row.addView(title);
        row.addView(label("Direct customer · " + (eligible ? "Permission through " + text(item, "permissionUntil")
                : permission.equals("WITHDRAWN") ? "Permission withdrawn" : "Permission expired or ineligible")));
        row.addView(label(selected && eligible ? "Selected for homepage" : "Outside homepage selection"));
        row.addView(button("Preview testimonial", name, () -> showDialog(new MaterialAlertDialogBuilder(requireContext())
                .setTitle(name).setMessage(text(item, "wording") + "\n\nDirect customer · Permission reference "
                        + text(item, "permissionReference"))
                .setPositiveButton("Close", null))));
        if (eligible || selected) row.addView(button(selected ? "Deselect" : "Select", name, () -> {
            JsonObject body = new JsonObject();
            body.addProperty("selected", !selected);
            model.change(id, "selection", body);
        }));
        if (!permission.equals("WITHDRAWN")) row.addView(button("Withdraw permission", name, () ->
                confirm("Withdraw publication permission?", () -> model.change(id, "withdraw", new JsonObject()))));
        row.addView(button("Delete testimonial", name, () ->
                confirm("Permanently delete this testimonial and its permission reference?",
                        () -> model.change(id, "delete", new JsonObject()))));
        binding.testimonialEntries.addView(row);
    }

    private void previewCollection() {
        StringBuilder message = new StringBuilder();
        JsonObject workspace = model.workspace;
        if (!workspace.getAsJsonObject("settings").get("enabled").getAsBoolean())
            message.append("Website publication is disabled.\n\n");
        JsonArray cards = workspace.getAsJsonArray("preview");
        if (cards.isEmpty()) message.append("No eligible testimonials currently selected.");
        for (JsonElement item : cards) {
            JsonObject card = item.getAsJsonObject();
            message.append(text(card, "wording")).append("\n").append(text(card, "displayName"))
                    .append(" · Shared directly with Nakorn Thai\n\n");
        }
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("Homepage collection")
                .setMessage(message).setPositiveButton("Close", null));
    }

    private void saveSettings() {
        JsonObject body = new JsonObject();
        body.addProperty("enabled", binding.testimonialEnabled.isChecked());
        body.addProperty("maximum", COUNTS[binding.testimonialMaximum.getSelectedItemPosition()]);
        body.addProperty("ordering", binding.testimonialOrder.getSelectedItemPosition() == 1 ? "ROTATE" : "NEWEST_SELECTED");
        body.addProperty("version", settingsVersion);
        model.save(body);
    }

    private void create() {
        String wording = binding.testimonialWording.getText().toString();
        String name = binding.testimonialName.getText().toString();
        String reference = binding.testimonialReference.getText().toString().trim();
        String granted = binding.testimonialGranted.getText().toString().trim();
        String until = binding.testimonialUntil.getText().toString().trim();
        if (wording.trim().isEmpty() || name.trim().isEmpty() || !reference.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")
                || !binding.testimonialDirect.isChecked() || !binding.testimonialPermission.isChecked()) {
            binding.testimonialMessage.setText("Enter the approved wording, public name and permission reference, and confirm both statements.");
            binding.testimonialMessage.requestFocus();
            return;
        }
        try {
            LocalDate.parse(granted);
            LocalDate.parse(until);
        } catch (DateTimeParseException invalid) {
            binding.testimonialGranted.setError("Enter both dates as YYYY-MM-DD.");
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("source", "DIRECT_CUSTOMER");
        body.addProperty("wording", wording);
        body.addProperty("displayName", name);
        body.addProperty("permissionReference", reference);
        body.addProperty("permissionGrantedOn", granted);
        body.addProperty("permissionUntil", until);
        body.addProperty("directCustomer", true);
        body.addProperty("publicationPermission", true);
        model.create(body);
    }

    private void clearForm() {
        binding.testimonialWording.setText("");
        binding.testimonialName.setText("");
        binding.testimonialReference.setText("");
        binding.testimonialGranted.setText("");
        binding.testimonialUntil.setText("");
        binding.testimonialDirect.setChecked(false);
        binding.testimonialPermission.setChecked(false);
        binding.testimonialForm.setVisibility(View.GONE);
    }

    private void spinner(Spinner view, String[] values) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        view.setAdapter(adapter);
    }

    private TextView label(String value) {
        TextView view = new TextView(requireContext());
        view.setText(value);
        return view;
    }

    private MaterialButton button(String label, String name, Runnable action) {
        MaterialButton button = new MaterialButton(requireContext());
        button.setText(label);
        button.setContentDescription(label + " for " + name);
        button.setEnabled(!model.busy);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void confirm(String title, Runnable action) {
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle(title).setNegativeButton("Cancel", null)
                .setPositiveButton("Confirm", (dialog, choice) -> action.run()));
    }

    private void showDialog(MaterialAlertDialogBuilder builder) {
        dismissDialog();
        dialog = builder.show();
    }

    private void dismissDialog() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private static String text(JsonObject item, String field) { return item.get(field).getAsString(); }

    @Override public void onDestroyView() {
        dismissDialog();
        binding = null;
        settingsVersion = -1;
        super.onDestroyView();
    }
}
