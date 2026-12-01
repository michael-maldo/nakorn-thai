package dev.techlabs.staffplatform;

import static org.junit.Assert.*;
import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.printing.formatting.DetailedPickupDocketFormatter;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;

public class DetailedPickupDocketTest {
  private PrinterProfile profile(int width) {
    PrinterProfile p=new PrinterProfile();p.driver="escpos";p.compatibilityConfirmed=true;
    p.paperWidth=width;p.docketFormat="DETAILED_PICKUP";return p;
  }
  private Order order() {
    return new Gson().fromJson("{\"reference\":\"11665\",\"customerName\":\"Sample Customer\","
        +"\"phone\":\"04XX XXX XXX\",\"fulfilment\":\"PICKUP\",\"currency\":\"AUD\","
        +"\"paymentStatus\":\"PAYMENT_DUE\",\"totalMinor\":2390,\"subtotalMinor\":2390,"
        +"\"createdAt\":\"2026-11-24T04:40:00Z\",\"estimatedReadyAt\":\"2026-11-24T04:56:00Z\","
        +"\"notes\":\"No peanuts\",\"items\":[{\"quantity\":1,\"dishName\":\"Garlic and Pepper\","
        +"\"unitPriceMinor\":2390,\"lineTotalMinor\":2390,\"selectedOptions\":[{\"optionGroupName\":\"Choice\","
        +"\"optionName\":\"Chicken\",\"quantity\":1,\"priceDeltaMinor\":0}]}]}",Order.class);
  }
  private String text(byte[] data) {
    String s=new String(data,StandardCharsets.US_ASCII);
    return s.replace("\u001b@", "").replace("\u001ba\u0000","").replace("\u001ba\u0001","")
        .replace("\u001bE\u0000","").replace("\u001bE\u0001","").replace("\u001dVB\u0000","");
  }
  @Test public void golden32IncludesExactFieldsAndNeverInventsPayment() {
    byte[] data=DetailedPickupDocketFormatter.format(profile(58),order());
    String expected="--------------------------------\n"
        +"Sample Customer           PICKUP\n#11665\n--------------------------------\n"
        +"Pickup time       24 Nov 3:56 PM\nPayment status       PAYMENT DUE\nCurrency                     AUD\n"
        +"--------------------------------\n1 x Garlic and Pepper     $23.90\n"
        +"    CHOICE\n        1 x Chicken        $0.00\n\n--------------------------------\n"
        +"Subtotal                  $23.90\nTotal                     $23.90\n"
        +"Paid                 Unavailable\nAmount due           Unavailable\n"
        +"--------------------------------\nCustomer name\nSample Customer\n\n"
        +"Phone number\n04XX XXX XXX\n\nOrder instructions\nNo peanuts\n"
        +"--------------------------------\nOrder placed 24 Nov 2026 3:40 PM\n\n";
    assertEquals(expected,text(data));
    assertArrayEquals(new byte[]{0x1b,'@'},Arrays.copyOf(data,2));
    assertArrayEquals(new byte[]{0x1d,0x56,0x42,0},Arrays.copyOfRange(data,data.length-4,data.length));
  }
  @Test public void longContentFitsBothWidthsAndUsesTimezone() {
    Order o=new Gson().fromJson("{\"reference\":\"verylongorderreference12345678901234567890\","
        +"\"customerName\":\"A Very Long Customer Name That Must Never Overlap Pickup\","
        +"\"currency\":\"AUD\",\"totalMinor\":99999999999,\"paymentStatus\":\"PAID\","
        +"\"createdAt\":\"2026-01-20T01:00:00Z\",\"items\":[{\"quantity\":12,"
        +"\"dishName\":\"Long noodles and chicken and other very long ingredients\","
        +"\"lineTotalMinor\":99999999999,\"selectedOptions\":[{\"optionGroupName\":\"Allergy\","
        +"\"optionName\":\"No peanuts or sesame please\",\"quantity\":2,\"priceDeltaMinor\":250}]}]}",Order.class);
    for(int width:new int[]{58,80}) {
      String docket=text(DetailedPickupDocketFormatter.format(profile(width),o));
      for(String line:docket.split("\n"))assertTrue(line,line.length()<=(width==58?32:48));
      assertTrue(docket,docket.contains("PAID"));assertTrue(docket,docket.contains("$60.00"));assertFalse(docket,docket.contains(" each"));
      assertTrue(docket.replaceAll("\\s+", " ").contains("20 Jan 2026 12:00 PM"));assertTrue(docket.contains("Unavailable"));
    }
  }
  @Test public void emphasisIsAppliedAndResetForValuesItemsAndModifierGroups() {
    String raw=new String(DetailedPickupDocketFormatter.format(profile(58),order()),StandardCharsets.US_ASCII);
    assertTrue(raw.contains("Pickup time       \u001bE\u000124 Nov 3:56 PM\u001bE\u0000"));
    assertTrue(raw.contains("\u001bE\u00011 x Garlic and Pepper     $23.90\n\u001bE\u0000"));
    assertTrue(raw.contains("    CHOICE\n        1 x Chicken"));
    assertTrue(raw.contains("\u001bE\u0001Total                     $23.90\n\u001bE\u0000"));
    assertTrue(raw.contains("\u001ba\u0000\u001bE\u0000\n\u001dVB\u0000"));
  }
  @Test public void nonAsciiAndControlCharactersAreNotEscPosCommands() {
    Order o=new Gson().fromJson("{\"customerName\":\"René\\u001b@\",\"items\":[]}",Order.class);
    String t=text(DetailedPickupDocketFormatter.format(profile(58),o));
    assertTrue(t.contains("Ren??@"));assertFalse(t.contains("\u001b"));
  }
  @Test public void paymentReviewAndRefundAreNotReportedAsPaid() {
    Order review=order(); review.paymentReviewRequired=true;
    assertTrue(text(DetailedPickupDocketFormatter.format(profile(58),review)).contains("REVIEW REQUIRED"));
    Order refund=order(); refund.refundStatus="PENDING";
    assertTrue(text(DetailedPickupDocketFormatter.format(profile(58),refund)).contains("REFUND PENDING"));
  }
  @Test public void requiresConfirmedPrinterAndLeavesDefaultUnchanged() {
    PrinterProfile p=profile(58);p.compatibilityConfirmed=false;
    assertThrows(IllegalArgumentException.class,()->DetailedPickupDocketFormatter.format(p,order()));
    assertEquals("KITCHEN",new PrinterProfile().docketFormat);
  }
}
