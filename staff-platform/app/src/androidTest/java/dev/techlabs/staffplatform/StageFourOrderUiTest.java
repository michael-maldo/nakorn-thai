package dev.techlabs.staffplatform;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.allOf;
import static org.junit.Assert.*;

import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.Log;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.tabs.TabLayout;
import dev.techlabs.staffplatform.ordering.ui.OrderDetailDialog;
import dev.techlabs.staffplatform.printing.auth.SessionPrinterAuthorization;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import dev.techlabs.staffplatform.ordering.ui.OrdersViewModel;
import java.io.InputStreamReader;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class StageFourOrderUiTest {
  private static final String ID = "00000000-0000-0000-0000-000000000001";
  private TestStaffApplication app;
  private JsonObject order;
  private String originalRotation;

  @Before public void setup() throws Exception {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    app = (TestStaffApplication) instrumentation.getTargetContext().getApplicationContext();
    if ("true".equals(InstrumentationRegistry.getArguments().getString("stageFourRequireIsolation"))) {
      assertEquals("dev.techlabs.staffplatform.stage4acceptance", app.getPackageName());
      assertEquals("https://127.0.0.1:18443/", BuildConfig.API_BASE_URL);
    }
    originalRotation = shell("wm user-rotation").trim();
    assertTrue(originalRotation.matches("free|lock [0-3]"));
    app.reset(true);
    try (var reader = new InputStreamReader(instrumentation.getContext().getAssets().open("stage4-order.json"))) {
      order = JsonParser.parseReader(reader).getAsJsonObject();
    }
    await(app.sessions()::isAdmin);
  }

  @After public void restoreRotation() throws Exception {
    if (originalRotation != null && originalRotation.matches("free|lock [0-3]"))
      shell("wm user-rotation " + originalRotation);
  }

  @Test public void mixedOrderDetailsRotationAndManualReprintWithNoPrinter() throws Exception {
    order.addProperty("status", "NEW");
    loadOrder();
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      orient(scenario, Configuration.ORIENTATION_PORTRAIT);
      openOrders();
      awaitCard(scenario, "NEW");
      onView(allOf(withId(R.id.cardBody), isDescendantOfA(orderCard("NEW"))))
          .check(matches(withText(containsString("2 × Family Dinner Combo"))));
      screenshot("mixed-order-board-portrait");
      openDetail("NEW");
      verifyDetails(scenario);
      screenshot("mixed-order-detail-portrait");
      orient(scenario, Configuration.ORIENTATION_LANDSCAPE);
      verifyDetails(scenario);
      screenshot("mixed-order-detail-landscape");
      var viewModel = viewModel(scenario);
      order.addProperty("status", "ACCEPTED");
      loadOrder();
      app.ordersGraph().monitor.refresh();
      await(() -> "ACCEPTED".equals(app.ordersGraph().monitor.snapshot().find(ID).status));
      onView(withText("Reprint FOH docket")).inRoot(isDialog()).perform(scrollTo(), click());
      await(() -> hasPrintOutcome(viewModel));
      onView(withText("Close")).inRoot(isDialog()).perform(click());
      screenshot("manual-reprint-no-printer");
      assertSidebar(scenario, true);
      onView(withId(R.id.menuToggleButton)).perform(click());
      assertSidebar(scenario, false);
      selectAcceptedTabIfVisible(scenario);
      awaitCard(scenario, "ACCEPTED");
      openDetail("ACCEPTED");
      verifyDetails(scenario);
      screenshot("mixed-order-detail-collapsed-sidebar");
    }
  }

  @Test public void acceptanceRemainsAPrinterIndependentOrderOperation() {
    order.addProperty("status", "NEW");
    loadOrder();
    app.backend.orderWritesEnabled = true;
    app.backend.rejectOrderWrites = true;
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      openOrders();
      openDetail("NEW");
      var viewModel = viewModel(scenario);
      confirmAcceptance();
      await(() -> app.backend.orderWrites.get() == 1 && !app.ordersGraph().monitor.snapshot().busy);
      assertNull(viewModel.printingStatus.getValue());
      onView(withId(R.id.closeAction)).perform(click());
      app.backend.rejectOrderWrites = false;
      await(() -> app.ordersGraph().monitor.snapshot().canWrite());
      confirmAcceptance();
      await(() -> "ACCEPTED".equals(app.ordersGraph().monitor.snapshot().find(ID).status));
      assertNull(viewModel.printingStatus.getValue());
      scenario.recreate();
      assertEquals(2, app.backend.orderWrites.get());
      assertNull(viewModel(scenario).printingStatus.getValue());
    }
  }

  @Test public void receiptSendsThreeCopiesAndExplicitReprintSendsOne() throws Exception {
    order.addProperty("status", "NEW");
    app.backend.orderFixture = "[]";
    app.backend.orderWritesEnabled = true;
    org.junit.Assume.assumeTrue("Requires the separately packaged acceptance app",
        "dev.techlabs.staffplatform.stage4acceptance".equals(app.getPackageName()));
    var config = new PrinterConfigurationRepository(app, new SessionPrinterAuthorization(app.sessions()));
    var previousProfiles = config.load();
    var jobs = new java.util.concurrent.LinkedBlockingQueue<byte[]>();
    var loopback = java.net.InetAddress.getByName("127.0.0.1");
    var receiverThread = java.util.concurrent.Executors.newSingleThreadExecutor();
    try (var receiver = new java.net.ServerSocket(0, 4, loopback)) {
      var profile = new PrinterProfile();
      profile.name = "Stage 4 loopback fixture";
      profile.endpoint = loopback.getHostAddress();
      profile.port = receiver.getLocalPort();
      profile.driver = "escpos";
      profile.compatibilityConfirmed = true;
      config.save(java.util.List.of(profile));
      var received = receiverThread.submit(() -> {
        while (!receiver.isClosed()) {
          try (var socket = receiver.accept()) {
            socket.setSoTimeout(5000);
            jobs.add(socket.getInputStream().readAllBytes());
          } catch (java.net.SocketException closed) {
            if (!receiver.isClosed()) throw closed;
          }
        }
        return null;
      });
      try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
        await(() -> app.ordersGraph().monitor.snapshot().canWrite());
        assertTrue(jobs.isEmpty());
        loadOrder();
        app.ordersGraph().monitor.refresh();
        openOrders();
        awaitCard(scenario, "NEW");
        byte[] first = jobs.poll(8, java.util.concurrent.TimeUnit.SECONDS);
        assertFoh(first);
        byte[] kitchen = jobs.poll(8, java.util.concurrent.TimeUnit.SECONDS);
        assertKitchen(kitchen);
        assertArrayEquals(kitchen, jobs.poll(8, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(0, app.backend.orderWrites.get());
        openDetail("NEW");
        confirmAcceptance();
        await(() -> "ACCEPTED".equals(app.ordersGraph().monitor.snapshot().find(ID).status));
        assertNull("Acceptance must not dispatch another copy",
            jobs.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS));
        scenario.recreate();
        app.ordersGraph().monitor.refresh();
        await(() -> app.ordersGraph().monitor.snapshot().canWrite());
        assertEquals(1, app.backend.orderWrites.get());
        assertTrue("Recreation and refresh must not print", jobs.isEmpty());
        verifyDetails(scenario);
        onView(withText("Reprint FOH docket")).inRoot(isDialog()).perform(scrollTo(), click());
        byte[] reprinted = jobs.poll(8, java.util.concurrent.TimeUnit.SECONDS);
        assertFoh(reprinted);
        await(() -> sent(viewModel(scenario)));
        assertNull("Manual reprint should dispatch one copy",
            jobs.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS));
      } finally {
        receiver.close();
        received.get(6, java.util.concurrent.TimeUnit.SECONDS);
      }
    } finally {
      receiverThread.shutdownNow();
      config.save(previousProfiles);
    }
  }

  @Test
  @androidx.test.filters.SdkSuppress(minSdkVersion = 28)
  public void detailedPickupIncludesSyntheticComboAndHolidayTotals() {
    order.addProperty("status", "NEW");
    order.remove("estimatedReadyAt");
    order.addProperty("paymentReference", "SAFE-REF");
    var snapshot = new com.google.gson.Gson().fromJson(order,
        dev.techlabs.staffplatform.ordering.model.Order.class);
    for (int width : new int[]{58, 80}) {
      var profile = new PrinterProfile();
      profile.compatibilityConfirmed = true;
      profile.driver = "escpos";
      profile.docketFormat = "DETAILED_PICKUP";
      profile.paperWidth = width;
      profile.tmM30iiTypographyConfirmed = true;
      String bytes = new String(
          dev.techlabs.staffplatform.printing.KitchenDocketService.formatDocket(profile, snapshot, null),
          java.nio.charset.StandardCharsets.US_ASCII);
      assertTrue(bytes.contains("\u001dB\u0001"));
      assertTrue(bytes.endsWith("\u001dVB\u0000"));
      String text = bytes.replaceAll("\u001b[@2]|\u001b30|\u001b[MaE][\u0000\u0001]|\u001d[!B][\u0000\u0001\u0010\u0011]", "")
          .replaceAll("\\s+", " ");
      assertEquals(4, bytes.split("\u001d\\(L\u0002\u0000\u00302", -1).length - 1);
      for (String expected : new String[]{"4 x Pad Thai",
          "Subtotal $155.70",
          "Holiday surcharge (15%) $23.36", "Total $179.06", "SAFE-REF"}) {
        assertTrue(expected, text.contains(expected));
      }
      assertFalse(text.contains("Pickup time"));
    }
  }

  private static boolean sent(OrdersViewModel viewModel) {
    String status = viewModel.printingStatus.getValue();
    return status != null && status.contains("FOH docket sent");
  }

  private static String assertPreparation(byte[] bytes) {
    assertNotNull("Loopback receiver did not get a docket", bytes);
    String text = new String(bytes, java.nio.charset.StandardCharsets.US_ASCII).replaceAll("\\s+", " ");
    for (String detail : new String[]{"2 x Family Dinner Combo", "4 x Pad Thai", "8 x Sauce served",
        "1 x Pad Thai", "Vegetable", "Pack the ordinary Pad Thai separately."}) {
      assertTrue(detail, text.contains(detail));
    }
    assertArrayEquals(new byte[]{0x1d, 'V', 'B', 0},
        java.util.Arrays.copyOfRange(bytes, bytes.length - 4, bytes.length));
    return text;
  }

  private static void assertFoh(byte[] bytes) {
    String text = assertPreparation(bytes);
    for (String detail : new String[]{"FOH COPY", "$139.80", "$15.90", "$23.36", "$179.06", "PAYMENT DUE"}) {
      assertTrue(detail, text.contains(detail));
    }
  }

  private static void assertKitchen(byte[] bytes) {
    String text = assertPreparation(bytes);
    assertTrue(text.contains("KITCHEN COPY"));
    for (String forbidden : new String[]{"$", "Payment", "Subtotal", "Total", "Phone", "Amount", "Included"}) {
      assertFalse(forbidden, text.contains(forbidden));
    }
  }

  private static void assertSidebar(ActivityScenario<MainActivity> scenario, boolean expanded) {
    scenario.onActivity(activity -> assertEquals(expanded,
        new ViewModelProvider(activity).get(MainViewModel.class).getSidebarExpanded().getValue()));
  }

  private void loadOrder() {
    var orders = new JsonArray();
    orders.add(order);
    app.backend.orderFixture = orders.toString();
  }

  private void openOrders() {
    onView(withContentDescription("Orders")).perform(click());
    await(() -> app.ordersGraph().monitor.snapshot().find(ID) != null);
  }

  private static org.hamcrest.Matcher<android.view.View> orderCard(String status) {
    return withContentDescription("Order STAGE4, " + status + ". View details and actions.");
  }

  private void openDetail(String status) {
    onView(allOf(withId(R.id.cardTitle), isDescendantOfA(orderCard(status)))).perform(click());
  }

  private void awaitCard(ActivityScenario<MainActivity> scenario, String status) {
    var evidence = new AtomicReference<String>();
    int listId = "NEW".equals(status) ? R.id.orderListNew : R.id.orderListAccepted;
    var viewModel = viewModel(scenario);
    try {
      await(() -> {
        var rendered = new java.util.concurrent.atomic.AtomicBoolean();
        var snapshot = app.ordersGraph().monitor.snapshot();
        var order = snapshot.find(ID);
        scenario.onActivity(activity -> {
          TabLayout tabs = activity.findViewById(R.id.statusTabs);
          RecyclerView list = activity.findViewById(listId);
          var state = viewModel.state.getValue();
          var card = list == null ? null : list.findViewHolderForAdapterPosition(0);
          TextView body = card == null ? null : card.itemView.findViewById(R.id.cardBody);
          evidence.set("fixture=" + this.order.get("status") + ", decoded="
              + (order == null ? "missing" : order.status + "/" + order.comboLines().size())
              + ", error=" + snapshot.error + ", observed="
              + (state == null ? "missing" : state.column(status).size())
              + ", tab=" + (tabs == null ? "missing" : tabs.getSelectedTabPosition())
              + ", listShown=" + (list != null && list.isShown())
              + ", card=" + (body == null ? "unbound" : body.getText()));
          rendered.set(body != null && body.isShown()
              && orderCard(status).matches(card.itemView));
        });
        return rendered.get();
      });
    } catch (AssertionError timeout) {
      throw new AssertionError("Order card did not render. " + evidence.get(), timeout);
    } finally {
      Log.i("StageFourAcceptance", String.valueOf(evidence.get()));
    }
  }

  private void verifyDetails(ActivityScenario<MainActivity> scenario) {
    await(() -> {
      var ready = new java.util.concurrent.atomic.AtomicBoolean();
      scenario.onActivity(activity -> {
        var fragment = activity.getSupportFragmentManager().findFragmentByTag("order");
        if (fragment instanceof OrderDetailDialog) {
          var dialog = ((OrderDetailDialog) fragment).getDialog();
          TextView body = dialog == null ? null : dialog.findViewById(R.id.detailBody);
          ready.set(body != null && body.isShown() && body.hasWindowFocus()
              && body.getText().length() > 0);
        }
      });
      return ready.get();
    });
    onView(withId(R.id.detailBody)).inRoot(isDialog()).check(matches(withText(allOf(
        containsString("2 × Family Dinner Combo · $139.80"),
        containsString("4 × Pad Thai · Chicken"),
        containsString("8 × Sauce served separately"),
        containsString("1 × Pad Thai · Vegetable · $15.90"),
        containsString("Total $179.06 AUD")))));
  }

  private static void confirmAcceptance() {
    onView(withText("Accept order")).perform(scrollTo(), click());
    onView(withId(R.id.actionInput)).perform(replaceText("20"), closeSoftKeyboard());
    onView(withId(R.id.confirmAction)).perform(click());
  }

  private static OrdersViewModel viewModel(ActivityScenario<MainActivity> scenario) {
    var result = new AtomicReference<OrdersViewModel>();
    scenario.onActivity(activity -> result.set(new ViewModelProvider(activity, activity.ordersFactory())
        .get(OrdersViewModel.class)));
    return result.get();
  }

  private static boolean hasPrintOutcome(OrdersViewModel viewModel) {
    String status = viewModel.printingStatus.getValue();
    return status != null && status.contains("No enabled Kitchen printer")
        && status.contains("Order acceptance remains saved");
  }

  private static void selectAcceptedTabIfVisible(ActivityScenario<MainActivity> scenario) {
    var visible = new java.util.concurrent.atomic.AtomicBoolean();
    scenario.onActivity(activity -> {
      var tabs = activity.findViewById(R.id.statusTabs);
      visible.set(tabs != null && tabs.isShown());
    });
    if (visible.get()) onView(allOf(withText(containsString("Accepted")), isDescendantOfA(withId(R.id.statusTabs)))).perform(click());
  }

  private static void orient(ActivityScenario<MainActivity> scenario, int expected) throws Exception {
    scenario.onActivity(activity -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED));
    shell("wm user-rotation lock " + (expected == Configuration.ORIENTATION_LANDSCAPE ? 1 : 0));
    var ready = new java.util.concurrent.atomic.AtomicBoolean();
    await(() -> {
      scenario.onActivity(activity -> ready.set(activity.getResources().getConfiguration().orientation == expected));
      return ready.get();
    });
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
  }

  private static String shell(String command) throws Exception {
    try (var output = new android.os.ParcelFileDescriptor.AutoCloseInputStream(
        InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command));
        var buffer = new java.io.ByteArrayOutputStream()) {
      byte[] bytes = new byte[512];
      int size;
      while ((size = output.read(bytes)) != -1) buffer.write(bytes, 0, size);
      return buffer.toString("UTF-8");
    }
  }

  private static void await(BooleanSupplier condition) {
    long deadline = SystemClock.uptimeMillis() + 12000;
    while (!condition.getAsBoolean() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(25);
    assertTrue(condition.getAsBoolean());
  }

  private void screenshot(String name) throws Exception {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    instrumentation.waitForIdleSync();
    Bitmap bitmap = instrumentation.getUiAutomation().takeScreenshot();
    assertNotNull(bitmap);
    try (var output = app.openFileOutput(name + ".png", android.content.Context.MODE_PRIVATE)) {
      assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
    } finally {
      bitmap.recycle();
    }
  }
}
