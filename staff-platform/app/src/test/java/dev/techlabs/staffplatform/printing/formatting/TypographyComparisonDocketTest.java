package dev.techlabs.staffplatform.printing.formatting;

import static org.junit.Assert.*;

import dev.techlabs.staffplatform.printing.formatting.TypographyComparisonDocketFormatter.ColumnMode;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class TypographyComparisonDocketTest {
  private static PrinterProfile profile(int paper) {
    PrinterProfile profile = new PrinterProfile();
    profile.name = "Fixture";
    profile.endpoint = "192.0.2.1";
    profile.driver = "escpos";
    profile.compatibilityConfirmed = true;
    profile.paperWidth = paper;
    return profile;
  }

  @Test public void encodesAllSamplesAndResetsNativeTextAfterEachRaster() {
    for (int paper : new int[]{58, 80}) {
      for (ColumnMode mode : ColumnMode.values()) {
        int expectedWidth = paper == 58 ? 416 : mode == ColumnMode.STANDARD ? 576 : 544;
        List<String> rendered = new ArrayList<>();
        byte[] bytes = TypographyComparisonDocketFormatter.format(profile(paper), mode,
            (out, width, name, price, size, weight) -> {
              assertEquals(expectedWidth, width);
              rendered.add(size + "/" + weight + " " + name + " " + price);
              TypographyComparisonDocketFormatter.writeRaster(out, width, 1, new byte[width / 8]);
            });
        String raw = new String(bytes, StandardCharsets.US_ASCII);
        assertTrue(raw.contains("\u001bM\u0002\u001d!\u0011\u001bE\u0001"));
        assertTrue(raw.contains("\u001bM\u0000\u001d!\u0010\u001bE\u0001"));
        assertTrue(raw.contains("\u001d(L\u0002\u0000\u00302\u001dB\u0000\u001d!\u0000"
            + "\u001bM\u0000\u001bE\u0000\u001ba\u0000\u001b2    Protein: Chicken\n"));
        assertTrue(raw.endsWith("\u001dVB\u0000"));
        assertEquals(8, raw.split("    2 x Spring Rolls\n", -1).length - 1);
        assertEquals(15, rendered.size());
        for (String style : List.of("30/600", "30/700", "33/600", "33/700", "36/700")) {
          assertTrue(rendered.contains(style + " 1 x Green Curry AU$25.90"));
          assertTrue(rendered.contains(style + " 2 x Tom Yum Seafood Noodles Soup AU$59.80"));
          assertTrue(rendered.contains(style + " 1 x Family Combo Meal AU$79.90"));
        }
      }
    }
  }

  @Test public void encodesRasterHeaderAndPackedBits() {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    TypographyComparisonDocketFormatter.writeRaster(out, 16, 2, new byte[]{(byte) 128, 1, 0, 16});
    assertArrayEquals(new byte[]{
        29, 40, 76, 14, 0, 48, 112, 48, 1, 1, 49, 16, 0, 2, 0,
        (byte) 128, 1, 0, 16, 29, 40, 76, 2, 0, 48, 50
    }, out.toByteArray());
    assertThrows(IllegalArgumentException.class, () ->
        TypographyComparisonDocketFormatter.writeRaster(out, 584, 1, new byte[73]));
  }

  @Test public void wrapsByMeasuredWidthAndKeepsThePriceIntact() {
    var rows = TypographyComparisonDocketFormatter.layout("www iii iii", "$99", 16, 2,
        text -> text.chars().map(c -> c == 'w' ? 4 : 1).sum());
    assertEquals(3, rows.size());
    assertEquals("www iii", rows.get(0).name);
    assertEquals("iii", rows.get(1).name);
    assertEquals("$99", rows.get(2).price);
    var inline = TypographyComparisonDocketFormatter.layout("iii", "$99", 16, 2, String::length);
    assertEquals(1, inline.size());
    assertEquals("$99", inline.get(0).price);
  }
  @Test public void productionUsesS5OnlyForConfirmedEpsonItemsAndPrices() {
    var gson = new com.google.gson.Gson();
    var order = gson.fromJson("{\"reference\":\"S5-FIXTURE\",\"currency\":\"AUD\","
        + "\"paymentReference\":\"SAFE-REF\",\"totalMinor\":11627,"
        + "\"financialSnapshot\":{\"baseTotalMinor\":10580,\"holidaySurchargeMinor\":1047},"
        + "\"comboLines\":[{\"quantity\":1,\"name\":\"Family Combo Meal\",\"lineTotalMinor\":7990,"
        + "\"components\":[{\"quantity\":2,\"itemName\":\"Spring Rolls\"}]}],"
        + "\"items\":[{\"quantity\":1,\"dishName\":\"Green Curry\",\"lineTotalMinor\":2590,"
        + "\"variationName\":\"Chicken\"}]}", dev.techlabs.staffplatform.ordering.model.Order.class);
    for (int paper : new int[]{58, 80}) {
      PrinterProfile profile = profile(paper);
      List<String> calls = new ArrayList<>();
      var renderer = (TypographyComparisonDocketFormatter.RasterRenderer) (out, width, name, price, size, weight) -> {
        assertEquals(paper == 58 ? 416 : 544, width);
        assertEquals(30, size);
        assertEquals(700, weight);
        calls.add(name + " " + price);
        TypographyComparisonDocketFormatter.writeRaster(out, width, 1, new byte[width / 8]);
      };
      byte[] fallback = DetailedPickupDocketFormatter.format(profile, order, renderer);
      assertTrue(calls.isEmpty());
      assertTrue(new String(fallback, StandardCharsets.US_ASCII).contains("Green Curry"));
      profile.tmM30iiTypographyConfirmed = true;
      String output = new String(DetailedPickupDocketFormatter.format(profile, order, renderer),
          StandardCharsets.US_ASCII);
      assertEquals(List.of("1 x Family Combo Meal $79.90", "1 x Green Curry $25.90"), calls);
      assertTrue(output.contains("\u001dB\u0001"));
      assertTrue(output.contains("\u001d(L\u0002\u0000\u00302\u001dB\u0000\u001d!\u0000"
          + "\u001bM\u0000\u001bE\u0000\u001ba\u0000\u001b2    2 x Spring Rolls"));
      assertTrue(output.contains("Chicken"));
      assertTrue(output.contains("Holiday surcharge"));
      assertTrue(output.contains("$10.47"));
      assertTrue(output.contains("SAFE-REF"));
      assertTrue(output.contains("\u001d!\u0011\u001bE\u0001Total"));
      assertTrue(output.contains("$116.27"));
    }
  }

  @Test public void longUnbrokenNamesAndPricesFitWithoutLosingCharacters() {
    var rows = TypographyComparisonDocketFormatter.layout("LongUnbrokenName", "AU$12345678", 8, 1, String::length);
    assertEquals("LongUnbr", rows.get(0).name);
    assertEquals("okenName", rows.get(1).name);
    assertEquals("AU$12345", rows.get(2).price);
    assertEquals("678", rows.get(3).price);
  }
  @Test public void paidAndFreeSelectionsReconcileWithQuantityAndStoredTotals() {
    var order = new com.google.gson.Gson().fromJson(
        "{\"currency\":\"AUD\",\"subtotalMinor\":5780,\"totalMinor\":6270,"
            + "\"financialSnapshot\":{\"baseTotalMinor\":5700,\"holidaySurchargeMinor\":570},"
            + "\"items\":[{\"quantity\":2,\"dishName\":\"Tom Yum Soup\",\"variationName\":\"Large\","
            + "\"unitPriceMinor\":2890,\"lineTotalMinor\":5780,\"selectedOptions\":["
            + "{\"optionGroupName\":\"Choice of protein\",\"optionName\":\"Prawns\",\"quantity\":1,\"priceDeltaMinor\":600},"
            + "{\"optionGroupName\":\"Extras\",\"optionName\":\"Mushrooms\",\"quantity\":2,\"priceDeltaMinor\":100},"
            + "{\"optionGroupName\":\"Extras\",\"optionName\":\"Standard chilli preparation\",\"quantity\":1}]}]}",
        dev.techlabs.staffplatform.ordering.model.Order.class);
    for (int paper : new int[]{58, 80}) {
      PrinterProfile profile = profile(paper);
      profile.tmM30iiTypographyConfirmed = true;
      List<String> rendered = new ArrayList<>();
      byte[] docket = DetailedPickupDocketFormatter.format(profile, order, (out, width, name, price, size, weight) ->
          rendered.add(name + "|" + price + "|" + size + "/" + weight));
      assertEquals(List.of("2 x Tom Yum Soup|$41.80|30/700", "    CHOICE OF PROTEIN||22/400",
          "        2 x Prawns|$12.00|22/400", "    EXTRAS||22/400", "        4 x Mushrooms|$4.00|22/400",
          "        2 x Standard chilli preparation|$0.00|22/400"), rendered);
      String text = new String(docket, StandardCharsets.US_ASCII).replaceAll("\\s+", " ");
      for (String expected : List.of("$20.90 each", "Large", "Order adjustment -$0.80",
          "Subtotal $57.00", "Holiday surcharge $5.70", "$62.70")) {
        assertTrue(expected, text.contains(expected));
      }
    }
  }

  @Test public void comboWithAndWithoutOverrideReconcilesWithoutChargingComponentsAgain() {
    var gson = new com.google.gson.Gson();
    String fixture = "{\"currency\":\"AUD\",\"comboLines\":[{\"name\":\"Family Combo\",\"quantity\":1,"
        + "\"lineTotalMinor\":4590,@@\"components\":[{\"itemName\":\"Curry\",\"quantity\":2,"
        + "\"variationName\":\"Large\",\"options\":[{\"groupName\":\"Protein\",\"name\":\"Prawns\","
        + "\"quantity\":2,\"quantityPerComponent\":1,\"deltaMinor\":300}]}]}]}";
    for (boolean override : new boolean[]{false, true}) {
      var order = gson.fromJson(fixture.replace("@@", override ? "\"overridePriceMinor\":4590," : ""),
          dev.techlabs.staffplatform.ordering.model.Order.class);
      PrinterProfile profile = profile(58);
      profile.tmM30iiTypographyConfirmed = true;
      List<String> rendered = new ArrayList<>();
      byte[] output = DetailedPickupDocketFormatter.format(profile, order,
          (out, width, name, price, size, weight) -> rendered.add(name.trim() + "|" + price));
      assertEquals(List.of("1 x Family Combo|" + (override ? "$45.90" : "$39.90"), "PROTEIN|",
          "2 x Prawns|" + (override ? "Included" : "$6.00")), rendered);
      String text = new String(output, StandardCharsets.US_ASCII);
      assertTrue(text.contains("    2 x Curry"));
      assertTrue(text.contains("Large"));
      assertFalse(text.contains(" each"));
    }
  }
  @Test public void kitchenCopiesKeepPreparationButExcludeGeneratedPricesAndContactDetails() {
    var order = new com.google.gson.Gson().fromJson(
        "{\"reference\":\"FIXTURE\",\"customerName\":\"Example Guest\",\"phone\":\"5550100\","
            + "\"email\":\"fixture@example.invalid\",\"fulfilment\":\"PICKUP\",\"currency\":\"AUD\","
            + "\"createdAt\":\"2026-01-01T00:00:00Z\",\"notes\":\"Pack separately\",\"paymentMethod\":\"PAYPAL\","
            + "\"paymentReference\":\"SAFE-REF\",\"subtotalMinor\":8780,\"totalMinor\":9658,"
            + "\"financialSnapshot\":{\"baseTotalMinor\":8780,\"holidaySurchargeMinor\":878},"
            + "\"comboLines\":[{\"name\":\"Family Combo\",\"quantity\":1,\"lineTotalMinor\":4390,"
            + "\"overridePriceMinor\":4390,\"components\":[{\"itemName\":\"Rice\",\"quantity\":2,"
            + "\"options\":[{\"groupName\":\"Sauce\",\"name\":\"Extra chilli\",\"quantity\":2,\"deltaMinor\":100}]}]}],"
            + "\"items\":[{\"quantity\":2,\"dishName\":\"Tom Yum Seafood Noodles Soup With Vegetables\","
            + "\"variationName\":\"Large\",\"lineTotalMinor\":4390,\"selectedOptions\":["
            + "{\"optionGroupName\":\"Protein\",\"optionName\":\"Prawns\",\"quantity\":1,\"priceDeltaMinor\":200},"
            + "{\"optionGroupName\":\"Protein\",\"optionName\":\"Chicken\",\"quantity\":1}]}]}",
        dev.techlabs.staffplatform.ordering.model.Order.class);
    for (int paper : new int[]{58, 80}) {
      PrinterProfile profile = profile(paper);
      profile.tmM30iiTypographyConfirmed = true;
      List<String> rasterRows = new ArrayList<>();
      TypographyComparisonDocketFormatter.RasterRenderer renderer = (out, width, name, price, size, weight) -> {
        assertEquals(paper == 58 ? 416 : 544, width);
        assertEquals("", price);
        rasterRows.add(name.trim() + "|" + size + "/" + weight);
        TypographyComparisonDocketFormatter.writeRaster(out, width, 1, new byte[width / 8]);
      };
      byte[] kitchen = DetailedPickupDocketFormatter.format(profile, order, renderer,
          DetailedPickupDocketFormatter.Copy.KITCHEN);
      assertEquals(List.of("1 x Family Combo|30/700", "SAUCE|22/400", "2 x Extra chilli|22/400",
          "2 x Tom Yum Seafood Noodles Soup With Vegetables|30/700", "PROTEIN|22/400",
          "2 x Prawns|22/400", "2 x Chicken|22/400"), rasterRows);
      String text = new String(kitchen, StandardCharsets.US_ASCII);
      for (String detail : List.of("KITCHEN COPY", "Example", "#FIXTURE", "PICKUP", "2 x Rice",
          "Large", "Pack separately", "Order placed")) {
        assertTrue(detail, text.contains(detail));
      }
      for (String forbidden : List.of("$", "Included", "Payment", "SAFE-REF", "Currency", "Subtotal",
          "Holiday", "Total", "Paid", "Amount due", "5550100", "fixture@example.invalid", "Pickup time")) {
        assertFalse(forbidden, text.contains(forbidden));
      }
      assertTrue(text.endsWith("\u001dVB\u0000"));
      String foh = new String(DetailedPickupDocketFormatter.format(profile, order, null,
          DetailedPickupDocketFormatter.Copy.FOH), StandardCharsets.US_ASCII);
      String accepted = new String(DetailedPickupDocketFormatter.format(profile, order, null),
          StandardCharsets.US_ASCII);
      assertEquals(accepted, foh.replace("\u001bE\u0001FOH COPY\n\u001bE\u0000", ""));
      for (String detail : List.of("$43.90", "$0.00", "$8.78", "$96.58", "5550100",
          "fixture@example.invalid", "SAFE-REF")) {
        assertTrue(detail, foh.contains(detail));
      }
    }
  }
  @Test public void kitchenPrintsAnActualPickupEstimateAndWrapsAnUnpricedLongName() {
    var order = new com.google.gson.Gson().fromJson(
        "{\"reference\":\"TIME\",\"estimatedReadyAt\":\"2026-01-01T07:30:00Z\","
            + "\"items\":[{\"quantity\":1,\"dishName\":\"Tom Yum Seafood Noodles Soup With Vegetables\"}]}",
        dev.techlabs.staffplatform.ordering.model.Order.class);
    for (int paper : new int[]{58, 80}) {
      PrinterProfile profile = profile(paper);
      profile.timezone = "UTC";
      String kitchen = new String(DetailedPickupDocketFormatter.formatKitchen(profile, order),
          StandardCharsets.US_ASCII);
      String text = kitchen.replaceAll("\u001b[@]|\u001b[aE][\u0000\u0001]|\u001dVB\u0000", "");
      assertTrue(text.replaceAll("\\s+", " ").contains("Pickup time 1 Jan 7:30 AM"));
      assertTrue(text.replaceAll("\\s+", " ")
          .contains("1 x Tom Yum Seafood Noodles Soup With Vegetables"));
      for (String visible : text.split("\n")) {
        assertTrue(visible, visible.length() <= (paper == 58 ? 32 : 48));
      }
    }
  }
}
