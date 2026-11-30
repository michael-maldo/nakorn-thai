package dev.techlabs.staffplatform.features.restaurantmenu.combos;

import com.google.gson.*;
import androidx.arch.core.executor.ArchTaskExecutor;
import androidx.arch.core.executor.TaskExecutor;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import org.junit.*;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.*;
import static dev.techlabs.staffplatform.features.restaurantmenu.combos.ComboMealsViewModel.*;

public final class ComboMealsViewModelTest {
    Fake repository;
    ComboMealsViewModel model;

    @Before public void setup() {
        ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor() {
            @Override public void executeOnDiskIO(Runnable runnable) { runnable.run(); }
            @Override public void postToMainThread(Runnable runnable) { runnable.run(); }
            @Override public boolean isMainThread() { return true; }
        });
        repository = new Fake();
        model = new ComboMealsViewModel(repository, Runnable::run);
    }

    @After public void close() {
        model.onCleared();
        ArchTaskExecutor.getInstance().setDelegate(null);
    }

    @Test public void emptyListAndSearchFilters() {
        assertTrue(model.authorized());
        assertTrue(model.hasLoaded);
        assertEquals(Screen.LIST, model.screen);
        JsonObject row = object("{\"name\":\"Family Dinner Combo\",\"active\":true}");
        model.search = "dinner";
        assertTrue(model.matches(row));
        model.filter = 2;
        assertFalse(model.matches(row));
        model.filter = 1;
        assertTrue(model.matches(row));
        model.search = "unrelated";
        assertFalse(model.matches(row));
    }

    @Test public void referencePricingAndOverrideValidation() {
        model.create();
        assertFalse(model.valid());
        model.draft.name = "Family Dinner Combo";
        add("thai", "main", 1990, 2);
        add("curry", "main", 2290, 1);
        add("rice", "main", 450, 2);
        add("spring", "main", 990, 1);
        assertEquals(Long.valueOf(8160), model.standard());
        assertTrue(model.valid());
        model.draft.override = true;
        model.draft.price = "69.90";
        assertEquals(Long.valueOf(6990), model.override());
        assertTrue(model.valid());
        assertEquals("$11.70 · 14.34%", ComboPricing.savings(1170, 8160));
        model.draft.price = "81.61";
        assertFalse(model.valid());
        model.draft.price = "69.901";
        assertFalse(model.valid());
        model.draft.price = "0.00";
        assertFalse(model.valid());
        model.draft.override = false;
        assertNull(model.override());
        assertTrue(model.valid());
    }

    @Test public void duplicatesMergeOnlyForTheSameCollectionVariationAndOptions() {
        model.create();
        add("thai", "main", 1990, 1);
        add("thai", "main", 1990, 1);
        add("thai", "special", 1890, 1);
        assertEquals(2, model.draft.lines.size());
        assertEquals(2, model.draft.lines.get(0).quantity);
        model.quantity(model.draft.lines.get(0), 1);
        assertEquals(3, model.draft.lines.get(0).quantity);
        model.quantity(model.draft.lines.get(0), -1);
        model.remove(model.draft.lines.get(1));
        assertEquals(Long.valueOf(3980), model.standard());
    }

    @Test public void fixedOptionsValidateSelectionsAndRetainExactConfiguration() {
        model.create();
        JsonObject source = entry("thai", "main", 1990);
        source.add("groups", JsonParser.parseString("[{\"active\":true,\"min\":1,\"max\":1,\"options\":["
                + "{\"id\":\"chicken\",\"name\":\"Chicken\",\"active\":true,\"delta\":300},"
                + "{\"id\":\"tofu\",\"name\":\"Tofu\",\"active\":true,\"delta\":100}]}]"));
        model.select(source);
        assertNull(model.choicePrice());
        model.option("chicken", 1, java.util.Arrays.asList("chicken", "tofu"));
        assertEquals(Long.valueOf(2290), model.choicePrice());
        model.addChoice();
        model.select(source);
        model.option("tofu", 1, java.util.Arrays.asList("chicken", "tofu"));
        model.addChoice();
        assertEquals(2, model.draft.lines.size());
        assertEquals("chicken", string(array(model.draft.lines.get(0).payload(), "options").get(0).getAsJsonObject(), "optionId"));
    }

    @Test public void authoritativePreviewReconcilesCurrentPrices() {
        model.create();
        model.draft.name = "Family";
        add("thai", "main", 1990, 2);
        model.preview();
        assertTrue(model.busy);
        repository.mutation.complete(definition(2190));
        assertEquals(Long.valueOf(4380), model.standard());
        assertTrue(model.authoritative());
        model.quantity(model.draft.lines.get(0), -1);
        assertFalse(model.authoritative());
    }

    @Test public void saveIsSingleFlightAndConflictRequiresReload() {
        model.create();
        model.draft.name = "Family";
        add("thai", "main", 1990, 1);
        String id = model.draft.id;
        model.save(); model.save();
        assertEquals(1, repository.writes);
        assertEquals(id, string(repository.payload, "id"));
        repository.mutation.completeExceptionally(new ApiFailure(409, "Version changed"));
        assertTrue(model.needsReload);
        assertFalse(model.valid());
        model.reload();
        repository.definition.completeExceptionally(new ApiFailure(404, "Missing"));
        assertFalse(model.needsReload);
        assertEquals(id, model.draft.id);
        assertTrue(model.dirty());
    }

    @Test public void successfulSaveReloadsAndLogoutDropsLateResults() {
        model.create();
        model.draft.name = "Family";
        add("thai", "main", 1990, 1);
        model.save();
        repository.mutation.complete(definition(1990));
        assertTrue(model.busy);
        repository.key = null;
        repository.callback.run();
        repository.definition.complete(definition(1990));
        assertFalse(model.authorized());
        assertNull(model.draft);
        assertEquals(Screen.LIST, model.screen);
    }

    @Test public void aPreservedOverrideAboveCurrentPriceRemainsEditable() {
        model.open("existing");
        JsonObject row = definition(1000);
        row.addProperty("overridePriceMinor", 6990);
        repository.definition.complete(row);
        assertTrue(model.authoritative());
        model.draft.description = "Changed";
        assertTrue(model.valid());
        assertTrue(model.dirty());
        model.draft.price = "25.00";
        assertFalse(model.valid());
    }

    private void add(String variation, String collection, int unit, int quantity) {
        model.select(entry(variation, collection, unit));
        model.choiceQuantity = quantity;
        model.addChoice();
    }

    private static JsonObject entry(String variation, String collection, int unit) {
        return object("{\"variationId\":\"" + variation + "\",\"collectionId\":\"" + collection
                + "\",\"itemName\":\"Pad Thai\",\"variationName\":\"Standard\",\"collectionName\":\"Menu\",\"available\":true,\"basePriceMinor\":" + unit + "}");
    }

    private static JsonObject definition(int price) {
        JsonObject result = object("{\"id\":\"existing\",\"version\":0,\"name\":\"Family\",\"active\":true,\"displayOrder\":0}");
        JsonObject line = entry("thai", "main", price);
        line.addProperty("quantity", 2);
        line.addProperty("unitPriceMinor", price);
        JsonArray lines = new JsonArray();
        lines.add(line);
        result.add("components", lines);
        return result;
    }

    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }

    private static final class Fake implements ComboMealRepository {
        String key = "admin";
        Runnable callback;
        int writes;
        JsonObject payload;
        final CompletableFuture<JsonObject> mutation = new CompletableFuture<>();
        final CompletableFuture<JsonObject> definition = new CompletableFuture<>();

        public String sessionKey() { return key; }
        public AutoCloseable observe(Runnable listener) { callback = listener; return () -> {}; }
        public CompletableFuture<JsonArray> list(String key, boolean choices) {
            return CompletableFuture.completedFuture(new JsonArray());
        }
        public CompletableFuture<JsonObject> get(String key, String id) { return definition; }
        public CompletableFuture<JsonObject> write(String key, String id, JsonObject body, boolean preview) {
            writes++; payload = body; return mutation;
        }
        public CompletableFuture<Void> delete(String key, String id, long version) {
            return CompletableFuture.completedFuture(null);
        }
        public CompletableFuture<byte[]> image(String key, String path) {
            return CompletableFuture.completedFuture(new byte[0]);
        }
    }
}
