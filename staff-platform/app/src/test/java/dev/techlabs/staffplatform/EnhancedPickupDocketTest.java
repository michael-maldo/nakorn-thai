package dev.techlabs.staffplatform;

import static org.junit.Assert.*;
import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.printing.formatting.DetailedPickupDocketFormatter;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class EnhancedPickupDocketTest {
  private PrinterProfile profile(int paper,boolean confirmed) {
    PrinterProfile p=new PrinterProfile();p.driver="escpos";p.compatibilityConfirmed=true;
    p.paperWidth=paper;p.tmM30iiTypographyConfirmed=confirmed;return p;
  }
  private Order order() {
    return new Gson().fromJson("{\"reference\":\"SYN-1\",\"customerName\":\"Example Customer With Long Name\","
      +"\"fulfilment\":\"PICKUP\",\"currency\":\"AUD\",\"totalMinor\":3190,\"subtotalMinor\":3190,"
      +"\"paymentStatus\":\"PAYMENT_DUE\",\"createdAt\":\"2026-01-01T00:00:00Z\","
      +"\"items\":[{\"quantity\":2,\"dishName\":\"Long Curry With Vegetables\","
      +"\"lineTotalMinor\":3190,\"selectedOptions\":[{\"optionGroupName\":\"Choice\","
      +"\"optionName\":\"Chicken\",\"quantity\":1}]}]}",Order.class);
  }
  @Test public void genericProfilesKeepOriginalSafePath() {
    for(int paper:new int[]{58,80}) {
      String raw=new String(DetailedPickupDocketFormatter.format(profile(paper,false),order()),StandardCharsets.US_ASCII);
      assertFalse(raw.contains("\u001dB\u0001"));
      assertFalse(raw.contains("\u001d!\u0011"));
      assertFalse(raw.contains("\u001d!\u0010"));
      assertTrue(raw.contains("Amount due"));
    }
  }
  @Test public void confirmedHeadersPadAndRestoreModesForBothWidths() {
    for(int paper:new int[]{58,80}) {
      byte[] bytes=DetailedPickupDocketFormatter.format(profile(paper,true),order());
      String raw=new String(bytes,StandardCharsets.US_ASCII);
      int start=raw.indexOf("\u001dB\u0001"),end=raw.indexOf("\u001dB\u0000",start);
      assertTrue(start>=0 && end>start);
      String body=raw.substring(start+3,end).replace("\u001bE\u0000","").replace("\u001bE\u0001","");
      for(String line:body.split("\n"))assertEquals(paper==80?24:16,line.length());
      assertTrue(raw.contains("\u001dB\u0000\u001d!\u0000\u001bE\u0000\u001b2\u001ba\u0000"));
      assertTrue(raw.contains("\u001d!\u0011\u001bE\u0001"));
      assertTrue(raw.contains("CHOICE"));assertTrue(raw.contains("2 x Chicken"));
      assertTrue(raw.contains("Paid"));assertTrue(raw.contains("Unavailable"));
      assertTrue(raw.endsWith("\u001dVB\u0000"));
      assertEquals(raw.indexOf("\u001dVB\u0000"),raw.lastIndexOf("\u001dVB\u0000"));
    }
  }
  @Test public void itemPriceAlignsAndLongNameWrapsInA5() {
    String name = "Long Curry With Vegetables and Seasonal Herbs From the Garden";
    Order order = order();
    order.items.get(0).dishName = name;
    String a5 = "\u001d!\u0010\u001bE\u0001";
    String reset = "\u001bE\u0000\u001d!\u0000";
    for (int paper : new int[]{58, 80}) {
      int width = paper == 58 ? 16 : 24;
      String raw = new String(DetailedPickupDocketFormatter.format(profile(paper, true), order),
          StandardCharsets.US_ASCII);
      int start = raw.indexOf(a5);
      assertTrue(start >= 0);
      assertTrue(raw.indexOf("\u001bM\u0000") < start && raw.contains("\u001bM\u0000"));
      int end = raw.indexOf(reset, start);
      assertTrue(end > start);
      String[] lines = raw.substring(start + a5.length(), end).split("\n");
      assertTrue(lines.length > 1);
      assertEquals(" ".repeat(width - "$31.90".length()) + "$31.90", lines[lines.length - 1]);
      String unpriced = String.join(" ", lines).replace("$31.90", "").replaceAll("\\s+", " ").trim();
      assertEquals("2 x " + name, unpriced);
      for (String line : lines) assertTrue(line, line.length() <= width);
      assertTrue(raw.indexOf("CHOICE", end) > end);
      assertTrue(raw.contains("\u001d!\u0011\u001bE\u0001Total"));
    }
  }

  @Test public void shortItemKeepsItsRightAlignedPriceOnTheA5Line() {
    Order order = order();
    order.items.get(0).dishName = "Tea";
    String name = "2 x Tea", price = "$31.90";
    for (int paper : new int[]{58, 80}) {
      int columns = paper == 58 ? 16 : 24;
      String raw = new String(DetailedPickupDocketFormatter.format(profile(paper, true), order),
          StandardCharsets.US_ASCII);
      String aligned = name + " ".repeat(columns - name.length() - price.length()) + price;
      assertTrue(raw.contains("\u001d!\u0010\u001bE\u0001" + aligned
          + "\n\u001bE\u0000\u001d!\u0000"));
    }
  }
  @Test public void oversizedAmountFallsBackToNormalWidthWithoutLosingDigits() {
    Order order=new Gson().fromJson("{\"reference\":\"1\",\"customerName\":\"Example\","
       +"\"totalMinor\":9223372036854775807,\"currency\":\"AUD\",\"items\":[]}",Order.class);
    String raw=new String(DetailedPickupDocketFormatter.format(profile(58,true),order),StandardCharsets.US_ASCII);
    assertTrue(raw.contains("$92233720368547758.07"));
  }
}
