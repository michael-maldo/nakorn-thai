package dev.techlabs.staffplatform.features.restaurantmenu.combos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.*;
import dev.techlabs.staffplatform.R;
import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.databinding.ComboMealCardBinding;
import dev.techlabs.staffplatform.databinding.FragmentComboMealsBinding;
import dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static dev.techlabs.staffplatform.features.restaurantmenu.combos.ComboMealsViewModel.*;

public final class ComboMealsFragment extends Fragment implements UnsavedNavigationGuard {
    private FragmentComboMealsBinding binding;
    private ComboMealsViewModel model;
    private ComboMealRepository repository;
    private Draft shownDraft;
    private Screen shownScreen;
    private List<String> collections = Collections.emptyList();
    private final Map<String, Bitmap> images = new LinkedHashMap<>();
    private boolean pickingImage;
    private boolean rendering;
    private Boolean wideEditor;
    private OnBackPressedCallback backCallback;

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle state) {
        Context context = new android.view.ContextThemeWrapper(requireContext(), R.style.ThemeOverlay_MenuParity);
        binding = FragmentComboMealsBinding.inflate(inflater.cloneInContext(context), container, false);
        return binding.getRoot();
    }

    @Override public void onViewCreated(@NonNull View view, Bundle state) {
        repository = new ComboMealRepository.Backend(((StaffPlatformApplication) requireActivity().getApplication()).sessions());
        for (View heading : new View[]{binding.comboTitle, binding.comboHeadingGeneral,
                binding.comboHeadingComponents, binding.comboHeadingPricing})
            androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        Handler handler = new Handler(Looper.getMainLooper());
        model = new ViewModelProvider(this, new ViewModelProvider.Factory() {
            @NonNull @Override public <T extends ViewModel> T create(@NonNull Class<T> type) {
                return type.cast(new ComboMealsViewModel(repository, handler::post));
            }
        }).get(ComboMealsViewModel.class);
        binding.comboBack.setOnClickListener(v -> back());
        binding.comboAdd.setOnClickListener(v -> model.create());
        binding.comboCancel.setOnClickListener(v -> leaveEditor());
        binding.comboAddItem.setOnClickListener(v -> { hideKeyboard(); model.selector(); });
        binding.comboChooseImage.setOnClickListener(v -> chooseImage());
        binding.comboCheck.setOnClickListener(v -> { hideKeyboard(); model.preview(); });
        binding.comboSave.setOnClickListener(v -> { hideKeyboard(); model.save(); });
        binding.comboPrice.setOnEditorActionListener((viewField, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            hideKeyboard();
            viewField.clearFocus();
            return true;
        });
        binding.comboDelete.setOnClickListener(v -> confirmDelete(model.draft.original));
        watch(binding.comboSearch, value -> { model.search = value; renderRows(); });
        watch(binding.comboItemSearch, value -> { model.selectorSearch = value; renderChoices(); });
        watch(binding.comboName, value -> { model.draft.name = value; renderPricing(); });
        watch(binding.comboDescription, value -> { model.draft.description = value; renderPricing(); });
        watch(binding.comboOrder, value -> { model.draft.order = value; renderPricing(); });
        watch(binding.comboPrice, value -> { model.draft.price = value; renderPricing(); });
        binding.comboActive.setOnCheckedChangeListener((button, checked) -> {
            if (!rendering && model.editable()) { model.draft.active = checked; renderPricing(); }
        });
        binding.comboOverride.setOnCheckedChangeListener((button, checked) -> {
            if (!rendering && model.editable()) { model.draft.override = checked; renderPricing(); }
        });
        spinner(binding.comboFilter, Arrays.asList("All statuses", "Active", "Inactive"));
        binding.comboFilter.setSelection(model.filter);
        selection(binding.comboFilter, index -> {
            if (!rendering && model.filter != index) { model.filter = index; renderRows(); }
        });
        selection(binding.comboCollection, index -> {
            if (rendering || index >= collections.size()) return;
            String value = index == 0 ? "" : collections.get(index);
            if (!model.collection.equals(value)) { model.collection = value; renderChoices(); }
        });
        binding.comboEditorPanel.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                responsive(right - left >= dp(690), bottom - top));
        backCallback = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() { back(); }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), backCallback);
        visibleText(binding.comboSearch, model.search);
        visibleText(binding.comboItemSearch, model.selectorSearch);
        model.changes().observe(getViewLifecycleOwner(), ignored -> render());
    }

    private void responsive(boolean wide, int height) {
        if (height <= 0 || wideEditor != null && wideEditor == wide) return;
        wideEditor = wide;
        LinearLayout columns = binding.comboEditorColumns;
        ViewGroup target = wide ? binding.comboEditorPanel : binding.comboEditorScroll;
        if (columns.getParent() != target) {
            ((ViewGroup) columns.getParent()).removeView(columns);
            target.addView(columns, new android.widget.FrameLayout.LayoutParams(-1, wide ? -1 : -2));
        }
        show(binding.comboEditorScroll, !wide);
        columns.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        binding.comboContentRail.setLayoutParams(wide
                ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams pricing = new LinearLayout.LayoutParams(wide ? dp(300) : -1, wide ? -1 : -2);
        if (wide) pricing.setMarginStart(dp(14));
        binding.comboPricingRail.setLayoutParams(pricing);
        binding.comboContentRail.setNestedScrollingEnabled(false);
        binding.comboPricingRail.setNestedScrollingEnabled(false);
    }

    private void render() {
        if (binding == null) return;
        boolean allowed = model.authorized(), list = model.screen == Screen.LIST,
                editor = model.screen == Screen.EDITOR;
        boolean changedScreen = shownScreen != model.screen;
        shownScreen = model.screen;
        show(binding.comboListPanel, allowed && list);
        show(binding.comboEditorPanel, allowed && editor);
        show(binding.comboSelectorPanel, allowed && !list && !editor);
        show(binding.comboBack, allowed && !list);
        backCallback.setEnabled(isResumed() && allowed && !list);
        binding.comboBack.setEnabled(!model.busy);
        binding.comboBack.setText(editor ? getString(R.string.combo_meals_title)
                : model.screen == Screen.SELECTOR ? "Combo editor" : "Menu items");
        binding.comboTitle.setText(list ? getString(R.string.combo_meals_title)
                : editor ? (model.draft.version == null ? "New combination" : "Edit combination")
                : model.screen == Screen.SELECTOR ? "Choose menu item" : "Configure component");
        binding.comboProgress.setVisibility(model.busy ? View.VISIBLE : View.INVISIBLE);
        renderMessage(allowed);
        if (!allowed) { pickingImage = false; return; }
        if (pickingImage && !model.busy) {
            pickingImage = false;
            if (model.message.isEmpty()) showImageDialog();
        }
        if (list) {
            shownDraft = null;
            binding.comboAdd.setEnabled(!model.busy && !model.needsReload);
            renderRows();
        } else if (editor) {
            boolean differentDraft = shownDraft != model.draft;
            renderEditor();
            if (changedScreen && differentDraft) binding.comboEditorScroll.scrollTo(0, 0);
        } else {
            show(binding.comboSelectorControls, model.screen == Screen.SELECTOR);
            if (model.screen == Screen.SELECTOR) {
                renderFilters();
                if (changedScreen) {
                    rendering = true;
                    visibleText(binding.comboItemSearch, model.selectorSearch);
                    binding.comboCollection.setSelection(Math.max(0, collections.indexOf(model.collection)));
                    rendering = false;
                    binding.comboSelectorScroll.scrollTo(0, 0);
                }
                renderChoices();
            } else {
                renderConfiguration();
                if (changedScreen) binding.comboSelectorScroll.scrollTo(0, 0);
            }
        }
    }

    private void renderMessage(boolean allowed) {
        String message = allowed ? model.message : "Administrator sign-in is required.";
        if ("Current pricing verified.".equals(message) && !model.authoritative()) message = "";
        show(binding.comboMessage, !message.isEmpty());
        binding.comboMessage.setText(message);
    }

    private void renderRows() {
        if (binding == null || model.screen != Screen.LIST) return;
        LinearLayout rows = binding.comboRows;
        rows.removeAllViews();
        action(rows, "Reload", !model.busy, model::reload);
        int shown = 0;
        for (JsonElement element : model.rows) {
            JsonObject meal = element.getAsJsonObject();
            if (!model.matches(meal)) continue;
            shown++;
            JsonArray lines = array(meal, "components");
            int quantity = 0;
            for (JsonElement line : lines) quantity += integer(line.getAsJsonObject(), "quantity");
            boolean active = flag(meal, "active"), available = flag(meal, "available");
            String cost = "Standard price  " + ComboPricing.dollars(number(meal, "standardPriceMinor"))
                    + "\nSelling price  " + ComboPricing.dollars(number(meal, "effectivePriceMinor"));
            Long savings = number(meal, "savingsMinor");
            Long standard = number(meal, "standardPriceMinor");
            if (savings != null && savings > 0 && standard != null) cost += "\nSaves " + ComboPricing.savings(savings, standard);
            String detail = (active ? (available ? "Active · Available" : "Active · Unavailable") : "Inactive")
                    + "\n" + lines.size() + " components · " + quantity + " total items";
            String description = string(meal, "description"), warning = string(meal, "pricingWarning");
            if (!description.isEmpty()) detail += "\n" + description;
            var card = card(rows, string(meal, "name"), detail + "\n\n" + cost);
            if (!warning.isEmpty()) text(card.comboCardActions, warning, 14);
            if (active && !available) text(card.comboCardActions, reasons(meal), 14);
            thumbnail(card.comboCardActions, nested(meal, "image"));
            boolean enabled = !model.busy && !model.needsReload;
            LinearLayout actions = horizontal(card.comboCardActions);
            action(actions, "Edit", enabled, () -> model.open(string(meal, "id")));
            action(actions, "Delete", enabled, () -> confirmDelete(meal));
        }
        if (shown == 0) text(rows, model.busy ? "Loading combo meals…"
                : !model.hasLoaded ? "Combo meals could not be loaded. Select Reload to try again."
                : model.rows.isEmpty() ? getString(R.string.combo_empty, getString(R.string.combo_add))
                : "No combo meals match this search.", 16);
    }

    private void renderEditor() {
        Draft draft = model.draft;
        var pricingRail = binding.comboPricingRail;
        int pricingScroll = pricingRail.getScrollY();
        boolean preservePricing = shownDraft == draft && Boolean.TRUE.equals(wideEditor);
        if (shownDraft != draft) {
            rendering = true;
            visibleText(binding.comboName, draft.name); visibleText(binding.comboDescription, draft.description);
            visibleText(binding.comboOrder, draft.order); visibleText(binding.comboPrice, draft.price);
            binding.comboActive.setChecked(draft.active); binding.comboOverride.setChecked(draft.override);
            rendering = false;
            shownDraft = draft;
        }
        boolean editable = model.editable();
        binding.comboName.setEnabled(editable); binding.comboDescription.setEnabled(editable);
        binding.comboOrder.setEnabled(editable); binding.comboActive.setEnabled(editable);
        binding.comboOverride.setEnabled(editable); binding.comboPrice.setEnabled(editable);
        binding.comboAddItem.setEnabled(editable); binding.comboChooseImage.setEnabled(editable);
        binding.comboCancel.setEnabled(!model.busy);
        show(binding.comboDelete, draft.version != null);
        binding.comboDelete.setEnabled(editable);
        show(binding.comboImage, draft.imageUrl != null);
        if (draft.imageUrl != null) loadImage(binding.comboImage, draft.imageUrl);
        binding.comboLines.removeAllViews();
        if (draft.lines.isEmpty()) text(binding.comboLines, "Add at least one item from the menu.", 15);
        for (Line line : draft.lines) {
            String details = line.subtitle + (line.optionsTitle.isEmpty() ? "" : "\n" + line.optionsTitle)
                    + "\n" + ComboPricing.dollars(line.unit) + (line.unit == null ? "" : " each")
                    + "\n" + (line.available ? "Available" : availability(line.reason));
            var item = card(binding.comboLines, line.title, details);
            Long total = null;
            try { if (line.unit != null) total = Math.multiplyExact(line.unit, line.quantity); }
            catch (ArithmeticException ignored) { }
            TextView amount = text(item.comboCardActions, "Line total  " + ComboPricing.dollars(total), 16);
            amount.setTypeface(amount.getTypeface(), android.graphics.Typeface.BOLD);
            quantity(item.comboCardActions, line.quantity, editable, delta -> {
                if (Boolean.TRUE.equals(wideEditor)) binding.comboPricingRail.scrollTo(0, 0);
                model.quantity(line, delta);
            });
            action(item.comboCardActions, "Remove component", editable, () -> model.remove(line));
        }
        renderPricing();
        if (preservePricing) pricingRail.post(() -> {
            if (binding != null && model.draft == draft && model.screen == Screen.EDITOR
                    && Boolean.TRUE.equals(wideEditor)) pricingRail.scrollTo(0, pricingScroll);
        });
    }

    private void renderPricing() {
        if (binding == null || model.draft == null) return;
        renderMessage(model.authorized());
        boolean override = model.draft.override;
        Long standard = model.standard(), price = model.override();
        Long effective = override ? price : standard;
        binding.comboPricingSource.setText(model.authoritative() ? "Backend pricing" : "Provisional · checked by the backend on save");
        binding.comboStandard.setText(getString(R.string.combo_standard) + "  " + ComboPricing.dollars(standard));
        show(binding.comboPriceWrap, override);
        String error = model.priceError();
        binding.comboPriceWrap.setError(error.isEmpty() ? null : error);
        binding.comboOrderWrap.setError(model.displayOrder() >= 0 ? null : "Use a display order from 0 to 9999.");
        binding.comboNameWrap.setError(model.draft.name.trim().isEmpty() && model.dirty() ? "Enter a combo name." : null);
        String warning = "";
        if (!model.draft.lines.isEmpty() && standard == null) warning = "Current standard price is unavailable. Review the components.";
        else if (price != null && standard != null && price > standard && error.isEmpty()) warning = "Special price exceeds the current standard price.";
        else if (model.draft.active && model.draft.lines.stream().anyMatch(line -> !line.available))
            warning = "At least one component is unavailable.";
        show(binding.comboWarning, !warning.isEmpty());
        binding.comboWarning.setText(warning);
        long savings = standard == null || effective == null ? 0 : Math.max(0, standard - effective);
        show(binding.comboSavings, savings > 0);
        if (savings > 0) binding.comboSavings.setText("Customer savings  " + ComboPricing.savings(savings, standard));
        binding.comboEffective.setText(ComboPricing.dollars(effective));
        binding.comboSave.setEnabled(model.valid() && model.dirty());
        binding.comboCheck.setEnabled(model.valid() || model.needsReload && !model.busy);
        binding.comboCheck.setText(model.needsReload ? "Reload saved definition" : getString(R.string.combo_check_prices));
        binding.comboCheck.setOnClickListener(v -> { hideKeyboard(); if (model.needsReload) model.reload(); else model.preview(); });
    }

    private void renderFilters() {
        List<String> values = new ArrayList<>();
        values.add("All collections");
        var names = new TreeSet<String>();
        for (JsonElement item : model.catalogue) names.add(string(item.getAsJsonObject(), "collectionName"));
        values.addAll(names);
        if (values.equals(collections)) return;
        rendering = true;
        collections = values;
        spinner(binding.comboCollection, values);
        binding.comboCollection.setSelection(Math.max(0, values.indexOf(model.collection)));
        rendering = false;
    }

    private void renderChoices() {
        if (binding == null || model.screen != Screen.SELECTOR) return;
        LinearLayout choices = binding.comboChoices;
        choices.removeAllViews();
        int matched = 0;
        for (JsonElement element : model.catalogue) {
            JsonObject item = element.getAsJsonObject();
            if (!model.matchesChoice(item)) continue;
            matched++;
            String details = string(item, "variationName") + " · " + string(item, "collectionName") + "\n"
                    + string(item, "categoryName") + " · From " + ComboPricing.dollars(number(item, "basePriceMinor")) + "\n"
                    + (flag(item, "available") ? "Available" : availability(string(item, "availabilityReason")));
            var card = card(choices, string(item, "itemName"), details);
            thumbnail(card.comboCardActions, nested(item, "image"));
            action(card.comboCardActions, "Select variation", !model.busy, () -> { hideKeyboard(); model.select(item); });
        }
        if (matched == 0) {
            text(choices, model.busy ? "Loading menu items…" : "No menu components match this search.", 16);
            if (!model.busy && !model.message.isEmpty()) action(choices, "Retry menu search", true, model::selector);
        }
    }

    private void renderConfiguration() {
        JsonObject choice = model.choice;
        if (choice == null) return;
        LinearLayout choices = binding.comboChoices;
        choices.removeAllViews();
        var summary = card(choices, string(choice, "itemName"),
                string(choice, "variationName") + " · " + string(choice, "collectionName"));
        thumbnail(summary.comboCardActions, nested(choice, "image"));
        if (!flag(choice, "available")) text(summary.comboCardActions, availability(string(choice, "availabilityReason")), 14);
        for (JsonElement element : array(choice, "groups")) {
            JsonObject group = element.getAsJsonObject();
            boolean single = "SINGLE".equals(string(group, "type"));
            int min = integer(group, "min"), max = integer(group, "max");
            var section = card(choices, string(group, "name"),
                    min == 0 ? "Optional · up to " + max : "Required · select " + min + (min == max ? "" : " to " + max));
            JsonArray options = array(group, "options");
            List<String> siblings = new ArrayList<>();
            for (JsonElement option : options) siblings.add(string(option.getAsJsonObject(), "id"));
            for (JsonElement candidate : options) {
                JsonObject option = candidate.getAsJsonObject();
                String id = string(option, "id");
                int amount = model.choiceOptions.getOrDefault(id, 0);
                boolean allowed = flag(group, "active") && flag(option, "active");
                String title = string(option, "name") + "  +" + ComboPricing.dollars(number(option, "delta"));
                if (single) {
                    var check = new com.google.android.material.checkbox.MaterialCheckBox(requireContext());
                    check.setText(title + (allowed ? "" : " · Unavailable")); check.setMinHeight(dp(48));
                    check.setChecked(amount != 0); check.setEnabled(allowed);
                    check.setOnCheckedChangeListener((button, checked) -> model.option(id, checked ? 1 : 0, siblings));
                    section.comboCardActions.addView(check);
                } else {
                    text(section.comboCardActions, title + (allowed ? "" : " · Unavailable"), 15);
                    quantity(section.comboCardActions, amount, allowed,
                            delta -> model.option(id, amount + delta, null), 0, Math.min(MAX_QUANTITY, max));
                }
            }
        }
        Long price = model.choicePrice();
        var totals = card(choices, "Component quantity", price == null ? "Complete the fixed option selections."
                : "Provisional unit price  " + ComboPricing.dollars(price));
        quantity(totals.comboCardActions, model.choiceQuantity, true, delta -> {
            model.choiceQuantity += delta; model.publish();
        });
        action(totals.comboCardActions, "Add to combo", price != null, model::addChoice);
    }

    private void chooseImage() {
        if (!model.editable()) return;
        if (model.catalogue.isEmpty()) {
            pickingImage = true;
            model.loadCatalogue(false);
        } else showImageDialog();
    }

    private void showImageDialog() {
        var options = new LinkedHashMap<String, JsonObject>();
        for (JsonElement item : model.catalogue) {
            JsonObject row = item.getAsJsonObject(), image = nested(row, "image");
            if (image != null) options.putIfAbsent(string(image, "id"), row);
        }
        var rows = new ArrayList<>(options.values());
        List<String> labels = rows.stream().map(row -> string(row, "itemName")).collect(Collectors.toList());
        labels.add(0, "No image");
        new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.combo_select_image)
                .setItems(labels.toArray(new String[0]), (dialog, position) -> {
                    var image = position == 0 ? null : nested(rows.get(position - 1), "image");
                    setImage(image);
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void setImage(JsonObject image) {
        if (!model.editable()) return;
        model.draft.imageId = image == null ? null : string(image, "id");
        model.draft.imageUrl = image == null ? null : string(image, "url");
        model.publish();
    }

    private void confirmDelete(JsonObject row) {
        new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.combo_delete)
                .setMessage("Delete “" + string(row, "name") + "”?")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.combo_delete, (dialog, which) -> model.delete(row)).show();
    }

    private void leaveEditor() {
        if (model.busy) return;
        if (model.dirty()) discardDialog(() -> { model.discard(); model.reload(); });
        else { model.discard(); model.reload(); }
    }

    private void discardDialog(Runnable after) {
        new MaterialAlertDialogBuilder(requireContext()).setTitle("Discard unsaved changes?")
                .setMessage("Your edits to this combo will be lost.")
                .setNegativeButton("Keep editing", null)
                .setPositiveButton("Discard", (dialog, which) -> { hideKeyboard(); after.run(); }).show();
    }

    @Override public boolean confirmNavigation(String destination) {
        return confirmLeave(() -> new ViewModelProvider(requireActivity())
                .get(dev.techlabs.staffplatform.MainViewModel.class).selectNavigation(destination));
    }

    public boolean confirmLeave(Runnable proceed) {
        if (model == null) return false;
        if (model.busy && model.draft != null) return true;
        if (!model.dirty()) {
            if (model.draft != null) model.discard();
            return false;
        }
        discardDialog(() -> {
            model.discard();
            proceed.run();
        });
        return true;
    }

    @Override public void onResume() {
        super.onResume();
        render();
    }

    @Override public void onPause() {
        backCallback.setEnabled(false);
        super.onPause();
    }

    private void back() {
        if (model.busy) return;
        hideKeyboard();
        switch (model.screen) {
            case LIST: break;
            case EDITOR: leaveEditor(); break;
            case SELECTOR: model.backToEditor(); break;
            case CONFIGURATION: model.screen = Screen.SELECTOR; model.publish(); break;
        }
    }

    private void watch(EditText input, Consumer<String> change) {
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!rendering && (input == binding.comboSearch || input == binding.comboItemSearch || model.editable()))
                    change.accept(s.toString());
            }
            public void afterTextChanged(Editable editable) {}
        });
    }

    private void spinner(Spinner spinner, List<String> entries) {
        var adapter = new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item, entries);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
    }

    private static void selection(Spinner spinner, Consumer<Integer> onSelect) {
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> parent) {}
            public void onItemSelected(AdapterView<?> parent, View view, int index, long id) { onSelect.accept(index); }
        });
    }

    private ComboMealCardBinding card(LinearLayout target, String title, String detail) {
        var row = ComboMealCardBinding.inflate(LayoutInflater.from(binding.getRoot().getContext()), target, true);
        row.comboCardTitle.setText(title); row.comboCardDetail.setText(detail);
        return row;
    }

    private LinearLayout horizontal(LinearLayout parent) {
        var row = new LinearLayout(parent.getContext());
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private TextView text(LinearLayout parent, String value, int size) {
        var view = new TextView(parent.getContext());
        view.setText(value); view.setTextSize(size); view.setTextColor(parent.getContext().getColor(R.color.menu_ink));
        view.setPadding(0, dp(6), 0, dp(6));
        parent.addView(view, new LinearLayout.LayoutParams(-2, -2));
        return view;
    }

    private MaterialButton action(LinearLayout parent, String title, boolean enabled, Runnable click) {
        var button = new MaterialButton(parent.getContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(title); button.setMinHeight(dp(48)); button.setEnabled(enabled);
        parent.addView(button, new LinearLayout.LayoutParams(-2, -2));
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private void quantity(LinearLayout parent, int quantity, boolean enabled, Consumer<Integer> delta) {
        quantity(parent, quantity, enabled, delta, 1, MAX_QUANTITY);
    }

    private void quantity(LinearLayout parent, int quantity, boolean enabled, Consumer<Integer> delta, int min, int max) {
        LinearLayout row = horizontal(parent);
        MaterialButton minus = action(row, "−", enabled && quantity > min, () -> delta.accept(-1));
        minus.setContentDescription("Decrease quantity"); minus.setMinWidth(dp(48));
        var count = text(row, Integer.toString(quantity), 17);
        count.setMinWidth(dp(46)); count.setGravity(android.view.Gravity.CENTER);
        count.setContentDescription("Quantity " + quantity);
        MaterialButton plus = action(row, "+", enabled && quantity < max, () -> delta.accept(1));
        plus.setContentDescription("Increase quantity"); plus.setMinWidth(dp(48));
    }

    private void thumbnail(LinearLayout parent, JsonObject image) {
        if (image == null) return;
        ImageView view = new ImageView(parent.getContext());
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setContentDescription(string(image, "altText"));
        parent.addView(view, new LinearLayout.LayoutParams(dp(100), dp(64)));
        loadImage(view, string(image, "url"));
    }

    private void loadImage(ImageView view, String path) {
        if (!path.startsWith("/media/menu/")) return;
        if (!path.equals(view.getTag())) view.setImageDrawable(null);
        view.setTag(path);
        if (images.containsKey(path)) { view.setImageBitmap(images.get(path)); return; }
        String key = model.key;
        repository.image(key, path).thenApplyAsync(bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.length))
                .thenAccept(bitmap -> new Handler(Looper.getMainLooper()).post(() -> {
                    if (getView() == null || bitmap == null || !Objects.equals(key, repository.sessionKey())) return;
                    if (images.size() >= 24) images.clear();
                    images.put(path, bitmap);
                    if (path.equals(view.getTag())) view.setImageBitmap(bitmap);
                }));
    }

    private static JsonObject nested(JsonObject source, String key) {
        return source.has(key) && source.get(key).isJsonObject() ? source.getAsJsonObject(key) : null;
    }

    private static String reasons(JsonObject meal) {
        List<String> reasons = new ArrayList<>();
        for (JsonElement reason : array(meal, "availabilityReasons")) reasons.add(availability(reason.getAsString()));
        return String.join(" · ", reasons);
    }

    private static String availability(String reason) {
        if (reason.isEmpty()) return "Unavailable";
        return reason.substring(0, 1) + reason.substring(1).toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static void show(View view, boolean visible) { view.setVisibility(visible ? View.VISIBLE : View.GONE); }
    private static void visibleText(EditText view, String value) { if (!value.contentEquals(view.getText())) view.setText(value); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void hideKeyboard() {
        var keyboard = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        keyboard.hideSoftInputFromWindow(binding.getRoot().getWindowToken(), 0);
    }
    @Override public void onDestroyView() {
        binding = null; pickingImage = false; shownDraft = null; shownScreen = null; wideEditor = null; collections = Collections.emptyList(); images.clear();
        super.onDestroyView();
    }
}
