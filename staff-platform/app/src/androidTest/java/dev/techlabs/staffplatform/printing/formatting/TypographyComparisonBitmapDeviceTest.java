package dev.techlabs.staffplatform.printing.formatting;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 28)
public class TypographyComparisonBitmapDeviceTest {
  @Test public void rasterUsesSelectedWidthAndKeepsWrappedPriceAtTheRightEdge() {
    for (int width : new int[]{416, 544, 576}) {
      Bitmap shortItem = TypographyComparisonDocketFormatter.renderBitmap(
          width, "1 x Tea", "AU$25.90", 36, 700);
      Bitmap longItem = TypographyComparisonDocketFormatter.renderBitmap(
          width, "2 x Tom Yum Seafood Noodles Soup", "AU$59.80", 36, 700);
      try {
        assertEquals(width, shortItem.getWidth());
        assertEquals(width, longItem.getWidth());
        assertTrue(longItem.getHeight() > shortItem.getHeight());
        int rightmost = -1;
        for (int y = 0; y < longItem.getHeight(); y++) {
          for (int x = 0; x < width; x++) {
            if (Color.red(longItem.getPixel(x, y)) < 128) rightmost = Math.max(rightmost, x);
          }
        }
        assertTrue(rightmost >= width - 10);
        assertTrue(rightmost < width - 1);
      } finally {
        shortItem.recycle();
        longItem.recycle();
      }
    }
  }
  @Test public void productionRasterMatchesThePhysicalCalibrationS5Bytes() {
    var order = new com.google.gson.Gson().fromJson(
        "{\"currency\":\"AUD\",\"items\":[{\"quantity\":1,\"dishName\":\"Green Curry\",\"lineTotalMinor\":2590}]}",
        dev.techlabs.staffplatform.ordering.model.Order.class);
    for (int paper : new int[]{58, 80}) {
      var profile = new dev.techlabs.staffplatform.printing.model.PrinterProfile();
      profile.name = "Synthetic Epson";
      profile.endpoint = "192.0.2.1";
      profile.driver = "escpos";
      profile.compatibilityConfirmed = true;
      profile.tmM30iiTypographyConfirmed = true;
      profile.paperWidth = paper;
      int dots = paper == 58 ? 416 : 544;
      var expected = new java.io.ByteArrayOutputStream();
      TypographyComparisonDocketFormatter.drawRaster(expected, dots, "1 x Green Curry", "$25.90", 30, 700);
      byte[] production = DetailedPickupDocketFormatter.format(profile, order);
      assertTrue(new String(production, java.nio.charset.StandardCharsets.ISO_8859_1)
          .contains(new String(expected.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1)));
    }
  }
}
