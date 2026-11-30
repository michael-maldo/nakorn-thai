package dev.techlabs.staffplatform.features.restaurantscheduling;

import androidx.arch.core.executor.*;
import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import static org.junit.Assert.*;

public class HolidayViewModelTest {
  static final String ID = "00000000-0000-0000-0000-000000000001";
  static class Fake implements HolidayRepository {
    String key = "admin", method, id; Long version; JsonObject body; int reads, writes;
    Runnable listener = () -> {};
    List<Holiday> result = new ArrayList<>();
    CompletableFuture<List<Holiday>> next;
    public String sessionKey() { return key; }
    public AutoCloseable observeSession(Runnable listener) { this.listener = listener; return () -> {}; }
    public CompletableFuture<List<Holiday>> load(String key) { reads++; return response(); }
    public CompletableFuture<List<Holiday>> mutate(String key, String method, String id, Long version, JsonObject body) {
      writes++; this.method = method; this.id = id; this.version = version; this.body = body; return response();
    }
    CompletableFuture<List<Holiday>> response() { return next == null ? CompletableFuture.completedFuture(result) : next; }
  }
  Fake fake; HolidayViewModel vm;
  @Before public void setup() {
    ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor() {
      public void executeOnDiskIO(Runnable r) { r.run(); }
      public void postToMainThread(Runnable r) { r.run(); }
      public boolean isMainThread() { return true; }
    });
    fake = new Fake();
  }
  void start() { vm = new HolidayViewModel(fake, Runnable::run); }
  void newHoliday() { vm.edit(null); vm.change("name", " Christmas "); vm.change("start", "2026-12-25"); }
  @After public void cleanup() { if (vm != null) vm.onCleared(); ArchTaskExecutor.getInstance().setDelegate(null); }
  @Test public void loadsAuthoritativeListAndRetainsDraftAndExpansion() {
    fake.next = new CompletableFuture<>(); start(); assertTrue(vm.current().busy);
    fake.next.complete(Collections.emptyList()); vm.edit(null); vm.change("name", "Break"); vm.toggle();
    assertEquals("Break", vm.current().draft.get("name")); assertFalse(vm.current().expanded); assertTrue(vm.current().dirty);
  }
  @Test public void createDefaultsEndDateTrimsAndRefreshesFromResult() {
    start(); newHoliday(); assertEquals("2026-12-25", vm.current().draft.get("end"));
    fake.result = Collections.singletonList(new HolidayRepository.Holiday(ID, "Christmas", LocalDate.parse("2026-12-25"),
        LocalDate.parse("2026-12-25"), "ONE_TIME", "", true, 0));
    vm.save(); assertEquals("POST", fake.method); assertEquals("Christmas", fake.body.get("name").getAsString());
    assertEquals(1, vm.current().holidays.size()); assertFalse(vm.current().editing);
  }
  @Test public void invalidNamesDatesAndAnnualCyclesNeverWrite() {
    start(); vm.edit(null); vm.change("start", "2026-12-25"); vm.save(); assertEquals(0, fake.writes);
    vm.change("name", "Break"); vm.change("end", "2026-12-24"); assertFalse(vm.current().valid);
    vm.change("end", "2027-12-25"); vm.change("recurrence", "ANNUAL"); assertFalse(vm.current().valid);
    vm.change("end", "2027-01-02"); assertTrue(vm.current().valid);
  }
  @Test public void editAndRemoveUseRecordIdAndVersion() {
    fake.result = Collections.singletonList(new HolidayRepository.Holiday(ID, "Break", LocalDate.parse("2026-12-25"),
        LocalDate.parse("2027-01-02"), "ANNUAL", "", false, 4));
    start(); vm.edit(vm.current().holidays.get(0)); assertFalse(vm.current().dirty);
    vm.change("active", "true"); vm.save(); assertEquals("PUT", fake.method);
    assertEquals(ID, fake.id); assertEquals(4, fake.body.get("version").getAsLong());
    vm.remove(ID, 4); assertEquals("DELETE", fake.method); assertEquals(Long.valueOf(4), fake.version);
  }
  @Test public void pendingMutationSuppressesDuplicatesAndKeepsListUntilRefresh() {
    start(); newHoliday(); fake.next = new CompletableFuture<>(); vm.save(); vm.save(); vm.load();
    assertEquals(1, fake.writes); assertEquals(1, fake.reads); assertTrue(vm.current().busy);
    fake.next.complete(Collections.emptyList()); assertFalse(vm.current().busy); assertFalse(vm.current().editing);
  }
  @Test public void validationAndNetworkErrorsRetainDraftAndUncertainOutcomeRequiresReload() {
    start(); newHoliday(); fake.next = new CompletableFuture<>(); vm.save();
    fake.next.completeExceptionally(new ApiFailure(400, "invalid")); assertTrue(vm.current().editing); assertFalse(vm.current().reloadRequired);
    fake.next = new CompletableFuture<>(); vm.save(); fake.next.completeExceptionally(new IOException("lost"));
    assertTrue(vm.current().reloadRequired); assertEquals(" Christmas ", vm.current().draft.get("name"));
    vm.save(); assertEquals(2, fake.writes);
    fake.next = CompletableFuture.completedFuture(Collections.emptyList()); vm.load();
    assertFalse(vm.current().reloadRequired); assertTrue(vm.current().editing);
  }
  @Test public void surchargeDraftSurvivesStateAndInvalidValuesDisableSaving() {
    start(); newHoliday(); assertEquals("0.00", vm.current().draft.get("surcharge"));
    vm.change("surcharge", "12.50");
    assertTrue(vm.current().valid); assertTrue(vm.current().dirty);
    assertEquals("12.50", vm.current().draft.get("surcharge"));
    vm.change("surcharge", "12.501"); assertFalse(vm.current().valid);
    vm.save(); assertEquals(0, fake.writes);
    vm.change("surcharge", "12.50"); vm.save();
    assertEquals("12.50", fake.body.get("surchargePercentage").getAsBigDecimal().toPlainString());
  }
  @Test public void revokedSessionRejectsLateData() {
    fake.next = new CompletableFuture<>(); start(); fake.key = null; fake.listener.run();
    fake.next.complete(Collections.emptyList()); assertFalse(vm.current().authorized); assertNull(vm.current().holidays);
  }
}
