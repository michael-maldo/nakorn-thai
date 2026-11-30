package dev.techlabs.staffplatform.features.restaurantmenu.combos;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.google.gson.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

public final class ComboMealsViewModel extends ViewModel {
    enum Screen { LIST, EDITOR, SELECTOR, CONFIGURATION }
    static final int MAX_QUANTITY = 20;
    private final ComboMealRepository repository;
    private final Executor ui;
    private final AutoCloseable subscription;
    private final MutableLiveData<Integer> changes = new MutableLiveData<>(0);
    String key;
    JsonArray rows = new JsonArray();
    JsonArray catalogue = new JsonArray();
    Screen screen = Screen.LIST;
    Draft draft;
    JsonObject choice;
    final SortedMap<String, Integer> choiceOptions = new TreeMap<>();
    int choiceQuantity = 1;
    String search = "", selectorSearch = "", collection = "", message = "";
    int filter;
    boolean busy, needsReload, hasLoaded;
    private boolean closed;
    private long ticket;
    private JsonObject preview;
    private JsonObject previewPayload;

    static final class Draft {
        String id = UUID.randomUUID().toString();
        Long version;
        String name = "", description = "", price = "", order = "0", imageId;
        String imageUrl;
        boolean active = true, override;
        Long originalOverride;
        JsonObject original;
        final List<Line> lines = new ArrayList<>();
    }

    static final class Line {
        final String variation, collection, title, subtitle, optionsTitle, reason;
        final SortedMap<String, Integer> options;
        final Long unit;
        final boolean available, valid;
        int quantity;

        Line(JsonObject source, SortedMap<String, Integer> options, String optionsTitle, Long unit,
             int quantity, boolean valid) {
            variation = string(source, "variationId"); collection = string(source, "collectionId");
            title = string(source, "itemName");
            subtitle = string(source, "variationName") + " · " + string(source, "collectionName");
            this.options = new TreeMap<>(options);
            this.optionsTitle = optionsTitle;
            this.unit = unit;
            this.quantity = quantity;
            available = flag(source, "available");
            reason = string(source, "availabilityReason");
            this.valid = valid;
        }

        boolean same(Line other) {
            return variation.equals(other.variation) && collection.equals(other.collection) && options.equals(other.options);
        }

        JsonObject payload() {
            JsonObject data = new JsonObject();
            data.addProperty("variationId", variation); data.addProperty("collectionId", collection);
            data.addProperty("quantity", quantity);
            JsonArray fixed = new JsonArray();
            for (Map.Entry<String, Integer> option : options.entrySet()) {
                JsonObject selection = new JsonObject();
                selection.addProperty("optionId", option.getKey()); selection.addProperty("quantity", option.getValue());
                fixed.add(selection);
            }
            data.add("options", fixed);
            return data;
        }
    }

    public ComboMealsViewModel(ComboMealRepository repository, Executor ui) {
        this.repository = repository; this.ui = ui;
        subscription = repository.observe(() -> ui.execute(this::sessionChanged));
        sessionChanged();
    }

    LiveData<Integer> changes() { return changes; }
    void publish() { changes.setValue(Objects.requireNonNull(changes.getValue()) + 1); }
    boolean authorized() { return key != null && key.equals(repository.sessionKey()); }

    private void sessionChanged() {
        String current = repository.sessionKey();
        if (Objects.equals(current, key)) return;
        ticket++;
        key = current; draft = null; choice = null; rows = new JsonArray(); catalogue = new JsonArray();
        screen = Screen.LIST; busy = false; needsReload = false; hasLoaded = false;
        search = ""; selectorSearch = ""; collection = ""; filter = 0; message = "";
        preview = null; previewPayload = null;
        publish();
        if (key != null) reload();
    }

    void reload() {
        if (busy || !authorized()) return;
        if (needsReload && draft != null) { resolve(draft.id, true); return; }
        long generation = begin();
        repository.list(key, false).whenComplete((data, failure) -> ui.execute(() -> {
            if (!current(generation)) return;
            busy = false;
            if (failure == null) { rows = data; hasLoaded = true; needsReload = false; }
            else message = problem(failure);
            publish();
        }));
    }

    void create() {
        if (!authorized() || busy || needsReload) return;
        draft = new Draft();
        draft.original = payload();
        screen = Screen.EDITOR; message = ""; publish();
    }

    void open(String id) {
        if (!authorized() || busy || needsReload) return;
        resolve(id, false);
    }

    private void resolve(String id, boolean uncertain) {
        long generation = begin();
        repository.get(key, id).whenComplete((data, failure) -> ui.execute(() -> {
            if (!current(generation)) return;
            busy = false;
            if (failure == null) {
                loadDraft(data); needsReload = false;
                if (uncertain) message = "Loaded the saved definition.";
            } else if (uncertain && status(failure) == 404) {
                needsReload = false;
                if (draft != null && draft.version == null) message = "No saved combo was found. You can review and save this draft.";
                else { draft = null; screen = Screen.LIST; reload(); return; }
            } else message = problem(failure);
            publish();
        }));
    }

    void selector() {
        loadCatalogue(true);
    }

    void loadCatalogue(boolean enterSelector) {
        if (!editable()) return;
        if (enterSelector) { screen = Screen.SELECTOR; selectorSearch = ""; collection = ""; }
        long generation = begin();
        repository.list(key, true).whenComplete((data, failure) -> ui.execute(() -> {
            if (!current(generation)) return;
            busy = false;
            if (failure == null) catalogue = data;
            else { catalogue = new JsonArray(); message = problem(failure); }
            publish();
        }));
    }

    void select(JsonObject entry) {
        if (!editable()) return;
        choice = entry; choiceOptions.clear(); choiceQuantity = 1; screen = Screen.CONFIGURATION; publish();
    }

    void option(String id, int amount, Collection<String> single) {
        if (!editable()) return;
        if (single != null) for (String sibling : single) choiceOptions.remove(sibling);
        if (amount > 0) choiceOptions.put(id, Math.min(MAX_QUANTITY, amount));
        else choiceOptions.remove(id);
        publish();
    }

    Long choicePrice() {
        if (choice == null) return null;
        try {
            long price = number(choice, "basePriceMinor");
            for (JsonElement element : array(choice, "groups")) {
                JsonObject group = element.getAsJsonObject();
                int count = 0;
                for (JsonElement candidate : array(group, "options")) {
                    JsonObject option = candidate.getAsJsonObject();
                    int amount = choiceOptions.getOrDefault(string(option, "id"), 0);
                    if (amount > 0 && (!flag(group, "active") || !flag(option, "active"))) return null;
                    count += amount;
                    price = Math.addExact(price, Math.multiplyExact(number(option, "delta"), amount));
                }
                if (count < integer(group, "min") || count > integer(group, "max")) return null;
            }
            return price;
        } catch (ArithmeticException invalid) { return null; }
    }

    void addChoice() {
        Long price = choicePrice();
        if (!editable() || price == null) return;
        List<String> names = new ArrayList<>();
        for (JsonElement element : array(choice, "groups")) for (JsonElement option : array(element.getAsJsonObject(), "options")) {
            JsonObject selected = option.getAsJsonObject();
            Integer quantity = choiceOptions.get(string(selected, "id"));
            if (quantity != null) names.add(string(selected, "name") + (quantity == 1 ? "" : " × " + quantity));
        }
        Line added = new Line(choice, choiceOptions, String.join(", ", names), price, choiceQuantity, true);
        for (Line line : draft.lines) {
            if (line.same(added)) {
                if (line.quantity + added.quantity > MAX_QUANTITY) { message = "A component can have at most 20 units."; publish(); return; }
                line.quantity += added.quantity;
                backToEditor();
                return;
            }
        }
        if (draft.lines.size() >= 30) { message = "A combo can contain at most 30 distinct components."; publish(); return; }
        draft.lines.add(added);
        backToEditor();
    }

    void backToEditor() { screen = Screen.EDITOR; choice = null; message = ""; publish(); }
    void quantity(Line line, int delta) {
        if (!editable()) return;
        line.quantity = Math.max(1, Math.min(MAX_QUANTITY, line.quantity + delta)); publish();
    }
    void remove(Line line) { if (editable()) { draft.lines.remove(line); publish(); } }
    boolean editable() { return authorized() && draft != null && !busy && !needsReload; }
    boolean dirty() {
        return draft != null && (!draft.original.equals(payload()) || draft.override && override() == null);
    }

    Long standard() {
        if (draft == null || draft.lines.isEmpty()) return null;
        try {
            long total = 0;
            for (Line line : draft.lines) {
                if (line.unit == null) return null;
                total = Math.addExact(total, Math.multiplyExact(line.unit, line.quantity));
            }
            return total;
        } catch (ArithmeticException invalid) { return null; }
    }

    Long override() { return draft.override ? ComboPricing.parse(draft.price) : null; }

    String priceError() {
        if (!draft.override) return "";
        Long price = override(), standard = standard();
        if (price == null) return "Enter a positive AUD amount with up to two decimal places.";
        if (Objects.equals(price, draft.originalOverride)) return "";
        return standard == null || price > standard ? "Special price must be no more than the current standard price." : "";
    }

    boolean valid() {
        if (!editable() || draft.name.trim().isEmpty() || draft.name.length() > 120 || draft.description.length() > 1000
                || draft.lines.isEmpty() || displayOrder() < 0 || !priceError().isEmpty()) return false;
        if (draft.lines.stream().allMatch(line -> line.valid)) return true;
        return draft.version != null && payload().get("components").equals(draft.original.get("components"));
    }

    int displayOrder() {
        if (!draft.order.trim().matches("[0-9]{1,4}")) return -1;
        return Integer.parseInt(draft.order.trim());
    }

    boolean authoritative() { return preview != null && draft != null && previewPayload.equals(payload()); }

    void preview() {
        if (!valid()) return;
        JsonObject snapshot = payload();
        long generation = begin();
        repository.write(key, draft.id, snapshot, true).whenComplete((data, failure) -> ui.execute(() -> {
            if (!current(generation)) return;
            busy = false;
            if (failure == null) {
                applyLines(data);
                preview = data;
                previewPayload = payload();
                message = "Current pricing verified.";
            } else message = problem(failure);
            publish();
        }));
    }

    void save() {
        if (!valid() || !dirty()) return;
        String id = draft.id;
        long generation = begin();
        repository.write(key, draft.version == null ? null : id, payload(), false)
                .whenComplete((data, failure) -> ui.execute(() -> {
                    if (!current(generation)) return;
                    busy = false;
                    if (failure == null) { needsReload = true; resolve(id, true); }
                    else mutationFailure(failure);
                }));
    }

    void delete(JsonObject entry) {
        if (busy || needsReload || !authorized()) return;
        String id = string(entry, "id");
        long generation = begin();
        repository.delete(key, id, number(entry, "version")).whenComplete((ignored, failure) -> ui.execute(() -> {
            if (!current(generation)) return;
            busy = false;
            if (failure == null) { discard(); reload(); }
            else mutationFailure(failure);
        }));
    }

    private void mutationFailure(Throwable failure) {
        int code = status(failure);
        needsReload = code == 409 || code == 0 || code >= 500;
        message = problem(failure) + (needsReload ? " Reload before retrying. The change may already have been saved." : "");
        publish();
    }

    void discard() {
        ticket++; draft = null; choice = null; preview = null; previewPayload = null;
        busy = false; needsReload = false; screen = Screen.LIST; message = ""; publish();
    }

    private void loadDraft(JsonObject value) {
        draft = new Draft();
        draft.id = string(value, "id"); draft.version = number(value, "version");
        draft.name = string(value, "name"); draft.description = string(value, "description");
        draft.active = flag(value, "active"); draft.order = string(value, "displayOrder");
        draft.originalOverride = number(value, "overridePriceMinor");
        draft.override = draft.originalOverride != null;
        draft.price = draft.override ? BigDecimal.valueOf(draft.originalOverride, 2).toPlainString() : "";
        JsonObject image = value.has("image") && value.get("image").isJsonObject() ? value.getAsJsonObject("image") : null;
        if (image != null) { draft.imageId = string(image, "id"); draft.imageUrl = string(image, "url"); }
        applyLines(value);
        draft.original = payload();
        preview = value; previewPayload = payload();
        screen = Screen.EDITOR;
    }

    private void applyLines(JsonObject value) {
        draft.lines.clear();
        for (JsonElement row : array(value, "components")) {
            JsonObject line = row.getAsJsonObject();
            SortedMap<String, Integer> options = new TreeMap<>();
            for (JsonElement entry : array(line, "options")) {
                JsonObject selected = entry.getAsJsonObject();
                options.put(string(selected, "optionId"), integer(selected, "quantity"));
            }
            List<String> names = new ArrayList<>();
            for (JsonElement entry : array(line, "fixedOptions")) {
                JsonObject selected = entry.getAsJsonObject();
                names.add(string(selected, "optionName") + " × " + integer(selected, "quantity"));
            }
            draft.lines.add(new Line(line, options, String.join(", ", names), number(line, "unitPriceMinor"),
                    integer(line, "quantity"), string(line, "configurationError").isEmpty()));
        }
    }

    JsonObject payload() {
        JsonObject data = new JsonObject();
        data.addProperty("id", draft.id); data.addProperty("version", draft.version);
        data.addProperty("name", draft.name); data.addProperty("description", draft.description);
        data.addProperty("active", draft.active); data.addProperty("displayOrder", displayOrder());
        data.addProperty("imageId", draft.imageId); data.addProperty("overridePriceMinor", override());
        JsonArray lines = new JsonArray();
        for (Line line : draft.lines) lines.add(line.payload());
        data.add("components", lines);
        return data;
    }

    boolean matches(JsonObject row) {
        return (filter == 0 || flag(row, "active") == (filter == 1))
                && string(row, "name").toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT));
    }

    boolean matchesChoice(JsonObject row) {
        return (collection.isEmpty() || collection.equals(string(row, "collectionName")))
                && (string(row, "itemName") + " " + string(row, "variationName")).toLowerCase(Locale.ROOT)
                    .contains(selectorSearch.toLowerCase(Locale.ROOT));
    }

    private long begin() { busy = true; message = ""; long latest = ++ticket; publish(); return latest; }
    private boolean current(long generation) { return !closed && generation == ticket && authorized(); }
    private static Throwable cause(Throwable error) {
        return error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
    }
    private static int status(Throwable error) { return cause(error) instanceof ApiFailure ? ((ApiFailure) cause(error)).status : 0; }
    private static String problem(Throwable error) {
        return cause(error) instanceof ApiFailure && cause(error).getMessage() != null
                ? cause(error).getMessage() : "The combo service could not be reached. Try reloading.";
    }

    static String string(JsonObject data, String key) {
        JsonElement value = data.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }
    static Long number(JsonObject data, String key) { return string(data, key).isEmpty() ? null : data.get(key).getAsLong(); }
    static int integer(JsonObject data, String key) { return data.get(key).getAsInt(); }
    static boolean flag(JsonObject data, String key) { return Boolean.parseBoolean(string(data, key)); }
    static JsonArray array(JsonObject data, String key) { return data.has(key) && data.get(key).isJsonArray() ? data.getAsJsonArray(key) : new JsonArray(); }

    @Override protected void onCleared() {
        closed = true; ticket++;
        try { subscription.close(); } catch (Exception ignored) { }
    }
}
