package dev.techlabs.staffplatform.printing.connection;

import static org.junit.Assert.*;

import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.ordering.ui.OrderPresentation;
import dev.techlabs.staffplatform.printing.KitchenDocketService;
import dev.techlabs.staffplatform.printing.auth.PrinterAuthorization;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.formatting.DetailedPickupDocketFormatter;
import dev.techlabs.staffplatform.printing.formatting.OnlineOrderDocketFormatter;
import dev.techlabs.staffplatform.printing.formatting.OrderDocketFormatter;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class ComboDocketTest {
  private static final byte[] CUT = {0x1d, 0x56, 0x42, 0x00};

  private static Order snapshot() throws Exception {
    try (var reader = new InputStreamReader(
        ComboDocketTest.class.getResourceAsStream("/stage4-order.json"), StandardCharsets.UTF_8)) {
      return new Gson().fromJson(reader, Order.class);
    }
  }

  @Test public void staffDetailsKeepGroupsAndUseThePersistedTotals() throws Exception {
    Order order = snapshot();
    String summary = OrderPresentation.items(order);
    assertTrue(summary.contains("2 × Family Dinner Combo"));
    assertTrue(summary.contains("1 × Pad Thai · Vegetable"));
    assertFalse(summary.contains("4 × Pad Thai"));
    String detail = OrderPresentation.detail(order, "FOH");
    assertTrue(detail.contains("2 × Family Dinner Combo · $139.80"));
    assertTrue(detail.contains("4 × Pad Thai · Chicken"));
    assertTrue(detail.contains("8 × Sauce served separately"));
    assertTrue(detail.contains("1 × Pad Thai · Vegetable · $15.90"));
    assertTrue(detail.contains("Subtotal $155.70"));
    assertTrue(detail.contains("Fixture Holiday surcharge (15%) $23.36"));
    assertTrue(detail.contains("Total $179.06 AUD"));
    assertFalse(OrderPresentation.detail(order, "BOH").contains("$139.80"));
  }

  @Test public void bothDocketsKeepExpandedQuantitiesAndWrapAtBothWidths() throws Exception {
    Order order = snapshot();
    for (int width : new int[]{58, 80}) {
      PrinterProfile profile = profile(width);
      String kitchen = text(OrderDocketFormatter.format(profile, order, null), width);
      String detailed = text(OnlineOrderDocketFormatter.format(profile, order, null), width);
      for (String docket : new String[]{kitchen, detailed}) {
        assertTrue(docket.contains("2 x Family Dinner Combo"));
        assertTrue(docket.contains("    4 x Pad Thai"));
        assertTrue(docket.contains("    4 x Steamed Rice"));
        assertTrue(docket.contains("        + 8 x Sauce served"));
        assertTrue(docket.contains("1 x Pad Thai"));
        assertFalse(docket.contains("8 x Pad Thai"));
      }
      assertFalse(kitchen.contains("$"));
      assertFalse(kitchen.contains("Fixture Guest"));
      assertTrue(detailed.contains("$139.80"));
      assertTrue(detailed.contains("$15.90"));
      assertTrue(detailed.contains("$155.70"));
      assertTrue(detailed.contains("$23.36"));
      assertTrue(detailed.contains("$179.06"));
      assertFalse(detailed.contains("$11.90"));
    }
  }

  @Test public void recoveredPickupLayoutKeepsComboAndFinancialSnapshots() throws Exception {
    var gson = new Gson();
    for (int paper : new int[]{58, 80}) {
      for (boolean comboOnly : new boolean[]{false, true}) {
        var fixture = gson.toJsonTree(snapshot()).getAsJsonObject();
        fixture.addProperty("status", "NEW");
        fixture.remove("estimatedReadyAt");
        fixture.addProperty("paymentReference", "SAFE-REF");
        if (comboOnly) fixture.add("items", new com.google.gson.JsonArray());
        var profile = profile(paper);
        profile.docketFormat = "DETAILED_PICKUP";
        profile.tmM30iiTypographyConfirmed = true;
        byte[] bytes = DetailedPickupDocketFormatter.format(profile, gson.fromJson(fixture, Order.class));
        String raw = new String(bytes, StandardCharsets.US_ASCII);
        assertTrue(raw.contains("\u001bM\u0000"));
        assertTrue(raw.contains("\u001b30\u001dB\u0001"));
        assertTrue(raw.contains("\u001d!\u0011\u001bE\u0001Total"));
        int columns = paper == 58 ? 16 : 24;
        String a5 = "\u001d!\u0010\u001bE\u0001";
        int start = raw.indexOf(a5);
        assertTrue(start >= 0);
        int end = raw.indexOf("\u001bE\u0000\u001d!\u0000", start);
        assertTrue(end > start);
        String[] comboLines = raw.substring(start + a5.length(), end).split("\n");
        String comboPrice = "$139.80";
        assertEquals(" ".repeat(columns - comboPrice.length()) + comboPrice, comboLines[comboLines.length - 1]);
        for (String line : comboLines) assertTrue(line, line.length() <= columns);
        assertEquals("2 x Family Dinner Combo", String.join(" ", Arrays.copyOf(comboLines, comboLines.length - 1))
            .replaceAll("\\s+", " ").trim());
        assertTrue(raw.endsWith("\u001dVB\u0000"));
        String docket = raw.replaceAll("\u001b[@2]|\u001b3[0]|\u001b[MaE][\u0000\u0001]|\u001d[!B][\u0000\u0001\u0010\u0011]|\u001dVB\u0000", "");
        for (String line : docket.split("\n")) assertTrue(line, line.length() <= (paper == 58 ? 32 : 48));
        String words = docket.replaceAll("\\s+", " ");
        assertTrue(words, words.contains("2 x Family") && words.contains("Dinner Combo"));
        assertTrue(words, words.contains("4 x Pad Thai") && words.contains("4 x Steamed Rice"));
        assertTrue(words, words.contains("8 x Sauce served separately") && words.contains("$0.00"));
        assertTrue(words, words.contains("Fixture Holiday") && words.contains("Holiday surcharge (15%) $23.36"));
        assertTrue(words, words.contains("Subtotal $155.70") && words.contains("Total $179.06"));
        assertTrue(words, words.contains("SAFE-REF") && words.contains("Payment status"));
        assertFalse(words, words.contains("Pickup time"));
        assertEquals(words, !comboOnly, java.util.regex.Pattern.compile("\\bVegetable\\b").matcher(words).find());
        assertEquals(words, !comboOnly, words.contains("$15.90"));
      }
    }
  }

  @Test public void separateComboGroupsRemainSeparateFromOrdinaryItems() throws Exception {
    var gson = new Gson();
    var root = gson.toJsonTree(snapshot()).getAsJsonObject();
    var second = root.getAsJsonArray("comboLines").get(0).deepCopy().getAsJsonObject();
    second.addProperty("comboId", "00000000-0000-0000-0000-000000000077");
    second.addProperty("name", "Second Combo");
    root.getAsJsonArray("comboLines").add(second);
    root.addProperty("paymentMethod", "PAYPAL");
    root.addProperty("paymentStatus", "PAID");
    Order order = gson.fromJson(root, Order.class);
    String docket = text(OnlineOrderDocketFormatter.format(profile(80), order, null), 80);
    assertTrue(docket.indexOf("2 x Family Dinner Combo") < docket.indexOf("2 x Second Combo"));
    assertTrue(docket.indexOf("2 x Second Combo") < docket.indexOf("1 x Pad Thai"));
    assertEquals(2, docket.split("    4 x Pad Thai", -1).length - 1);
    assertTrue(docket.contains("Status : PAID"));
  }

  @Test public void narrowDocketKeepsLargeAuthoritativeAmountsWithinPaperWidth() throws Exception {
    var gson = new Gson();
    var root = gson.toJsonTree(snapshot()).getAsJsonObject();
    root.getAsJsonObject("financialSnapshot").addProperty("holidaySurchargeMinor", 15432158);
    Order order = gson.fromJson(root, Order.class);
    String docket = text(OnlineOrderDocketFormatter.format(profile(58), order, null), 58);
    assertTrue(docket.contains("Holiday surcharge (15%)\n"));
    assertTrue(docket.contains("$154,321.58"));
  }

  @Test public void configuredServiceSendsExactDocketOverExistingTcpTransport() throws Exception {
    Order order = snapshot();
    var capture = Executors.newSingleThreadExecutor();
    var timer = Executors.newSingleThreadScheduledExecutor();
    try {
      for (boolean detailed : new boolean[]{false, true}) {
        try (var receiver = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
          receiver.setSoTimeout(5000);
          var bytes = capture.submit(() -> {
            try (var socket = receiver.accept()) {
              socket.setSoTimeout(5000);
              return socket.getInputStream().readAllBytes();
            }
          });
          PrinterProfile profile = profile(80);
          profile.docketFormat = detailed ? "DETAILED_ONLINE" : "KITCHEN";
          profile.endpoint = "127.0.0.1";
          profile.port = receiver.getLocalPort();
          PrinterAuthorization auth = new PrinterAuthorization() {
            public String sessionKey(Operation operation) { return "fixture"; }
            public AutoCloseable observe(Runnable listener) { return () -> {}; }
          };
          var config = new PrinterConfigurationRepository(new PrinterConfigurationRepository.Store() {
            public String read() { return "{\"schemaVersion\":1,\"profiles\":[" + new Gson().toJson(profile) + "]}"; }
            public boolean write(String value) { return false; }
          }, auth);
          var service = new KitchenDocketService(config, p -> new NetworkPrinterConnection(p, () -> true), Runnable::run, timer, auth);
          var status = new AtomicReference<String>();
          assertTrue(service.print(order, null, status::set));
          assertTrue(status.get(), status.get().contains("not device-confirmed"));
          byte[] captured = bytes.get(6, java.util.concurrent.TimeUnit.SECONDS);
          assertArrayEquals(detailed ? OnlineOrderDocketFormatter.format(profile, order, null)
              : OrderDocketFormatter.format(profile, order, null), captured);
          String directory = System.getenv("STAGE4_DOCKET_PREVIEWS");
          if (directory != null) {
            Path path = Path.of(directory);
            Files.createDirectories(path);
            Files.writeString(path.resolve(detailed ? "detailed-docket.txt" : "kitchen-docket.txt"), text(captured, 80));
          }
        }
      }
    } finally {
      capture.shutdownNow();
      timer.shutdownNow();
    }
  }

  private static PrinterProfile profile(int width) {
    var profile = new PrinterProfile();
    profile.name = "Fixture Kitchen";
    profile.driver = "escpos";
    profile.compatibilityConfirmed = true;
    profile.paperWidth = width;
    return profile;
  }

  private static String text(byte[] bytes, int width) {
    assertArrayEquals(CUT, Arrays.copyOfRange(bytes, bytes.length - CUT.length, bytes.length));
    String text = new String(bytes, 0, bytes.length - CUT.length, StandardCharsets.US_ASCII)
        .replace("\u001b@", "").replaceAll("\u001b[aE][\u0000\u0001]|\u001d![\u0000\u0011]", "");
    for (String line : text.split("\n"))
      assertTrue("Line exceeds print width: " + line, line.length() <= (width == 80 ? 48 : 32));
    return text;
  }
}
