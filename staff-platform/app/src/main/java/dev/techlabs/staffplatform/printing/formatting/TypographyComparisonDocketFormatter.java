package dev.techlabs.staffplatform.printing.formatting;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import dev.techlabs.staffplatform.printing.driver.EscPosPrinterDriver;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

/** Synthetic diagnostic for an explicitly confirmed TM-m30II and column mode. */
public final class TypographyComparisonDocketFormatter {
  public enum ColumnMode { STANDARD, ALTERNATE }

  private static final int ESC = 0x1b;
  private static final int GS = 0x1d;
  private static final int INSET = 4;
  static final int S5_SIZE = 30;
  static final int S5_WEIGHT = 700;
  private static final String[] LABELS = {
    "S1 - Font A normal bold", "S2 - Production A5",
    "S3 - Font C bold 2x2", "S4 - Sans 30 dots semibold",
    "S5 - Sans 30 dots bold", "S6 - Sans 33 dots semibold",
    "S7 - Sans 33 dots bold", "S8 - Sans 36 dots bold"
  };
  private static final String[][] ITEMS = {
    {"1 x Green Curry", "AU$25.90", "    Protein: Chicken"},
    {"2 x Tom Yum Seafood Noodles Soup", "AU$59.80", "    Chilli on the side"},
    {"1 x Family Combo Meal", "AU$79.90", "    2 x Spring Rolls", "    1 x Steamed Rice"}
  };

  private TypographyComparisonDocketFormatter() {}

  public static byte[] format(PrinterProfile profile, ColumnMode mode) {
    if (Build.VERSION.SDK_INT < 28) {
      throw new IllegalStateException("Typography comparison requires Android 9 or later.");
    }
    return format(profile, mode, TypographyComparisonDocketFormatter::drawRaster);
  }

  interface RasterRenderer {
    void write(ByteArrayOutputStream out, int width, String name, String price, int size, int weight);
  }

  static byte[] format(PrinterProfile profile, ColumnMode mode, RasterRenderer renderer) {
    if (mode == null) throw new IllegalArgumentException("Confirm the printer column mode.");
    if (profile == null || !new EscPosPrinterDriver().canPrint(profile)) {
      throw new IllegalArgumentException("An enabled, confirmed ESC/POS profile is required.");
    }
    profile.validate();
    int width = printableWidth(profile.paperWidth, mode);
    int fontACell = mode == ColumnMode.STANDARD ? 12 : 13;
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(ESC);
    out.write('@');
    reset(out);
    line(out, "EPSON TYPOGRAPHY COMPARISON");
    line(out, "DIAGNOSTIC - SYNTHETIC ORDER");
    line(out, profile.paperWidth + " mm / " + mode + " / " + width + " dots");
    for (int i = 0; i < LABELS.length; i++) {
      line(out, "");
      line(out, LABELS[i]);
      for (String[] item : ITEMS) {
        if (i < 3) {
          int cell = i == 0 ? fontACell : i == 1 ? 2 * fontACell : 18;
          nativeItem(out, width / cell, item[0], item[1], i);
        } else {
          int size = i < 5 ? S5_SIZE : i < 7 ? 33 : 36;
          int weight = i == 3 || i == 5 ? 600 : S5_WEIGHT;
          renderer.write(out, width, item[0], item[1], size, weight);
        }
        reset(out);
        for (int detail = 2; detail < item.length; detail++) line(out, item[detail]);
      }
    }
    line(out, "");
    bytes(out, new byte[]{GS, 'V', 'B', 0});
    return out.toByteArray();
  }

  static int printableWidth(int paperWidth, ColumnMode mode) {
    // Whole-byte widths within the Epson limits of 420, 576 and 546 dots.
    if (paperWidth == 58) return 416;
    return mode == ColumnMode.STANDARD ? 576 : 544;
  }

  private static void nativeItem(ByteArrayOutputStream out, int columns, String name, String price, int sample) {
    cmd(out, ESC, 'M', sample == 2 ? 2 : 0);
    EscPosTypography.size(out, sample == 2 ? 0x11 : sample == 1 ? EscPosTypography.DOUBLE_WIDTH : 0);
    cmd(out, ESC, 'E', 1);
    if (sample == 2) cmd(out, ESC, '3', 36);
    for (TextRow row : layout(name, price, columns, 1, String::length)) {
      String right = row.price.isEmpty() ? "" : " ".repeat(columns - row.name.length() - row.price.length()) + row.price;
      line(out, row.name + right);
    }
  }

  static final class TextRow {
    final String name;
    final String price;
    TextRow(String name, String price) {
      this.name = name;
      this.price = price;
    }
  }

  static List<TextRow> layout(String name, String price, int width, int gap,
      ToDoubleFunction<String> measure) {
    if (measure.applyAsDouble(name) + gap + measure.applyAsDouble(price) <= width) {
      return List.of(new TextRow(name, price));
    }
    List<TextRow> rows = new ArrayList<>();
    for (String text : wrap(name, width, measure)) rows.add(new TextRow(text, ""));
    for (String text : wrap(price, width, measure)) rows.add(new TextRow("", text));
    return rows;
  }

  private static List<String> wrap(String text, int width, ToDoubleFunction<String> measure) {
    List<String> lines = new ArrayList<>();
    String remaining = text.trim();
    while (!remaining.isEmpty()) {
      if (measure.applyAsDouble(remaining) <= width) {
        lines.add(remaining);
        break;
      }
      int end = 0;
      while (end < remaining.length()) {
        int next = remaining.offsetByCodePoints(end, 1);
        if (measure.applyAsDouble(remaining.substring(0, next)) > width) break;
        end = next;
      }
      if (end == 0) throw new IllegalArgumentException("A glyph exceeds the printable width.");
      int space = remaining.lastIndexOf(' ', end);
      if (space > 0) end = space;
      lines.add(remaining.substring(0, end));
      remaining = remaining.substring(end).trim();
    }
    return lines;
  }

  @android.annotation.TargetApi(28)
  static Bitmap renderBitmap(int width, String name, String price, int size, int weight) {
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setColor(Color.BLACK);
    paint.setTypeface(Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), weight, false));
    paint.setTextSize(size);
    String label = name.stripLeading();
    int left = INSET + (int) Math.ceil(paint.measureText(name.substring(0, name.length() - label.length())));
    List<TextRow> rows = layout(label, price, width - left - INSET, 12, paint::measureText);
    Paint.FontMetricsInt metrics = paint.getFontMetricsInt();
    int rowHeight = metrics.bottom - metrics.top + 2;
    Bitmap bitmap = Bitmap.createBitmap(width, 2 * INSET + rowHeight * rows.size(), Bitmap.Config.ARGB_8888);
    bitmap.eraseColor(Color.WHITE);
    Canvas canvas = new Canvas(bitmap);
    int baseline = INSET - metrics.top;
    for (TextRow row : rows) {
      canvas.drawText(row.name, left, baseline, paint);
      canvas.drawText(row.price, width - INSET - paint.measureText(row.price), baseline, paint);
      baseline += rowHeight;
    }
    return bitmap;
  }

  static void drawRaster(ByteArrayOutputStream out, int width, String name, String price, int size, int weight) {
    Bitmap bitmap = renderBitmap(width, name, price, size, weight);
    try {
      int height = bitmap.getHeight();
      int stride = width / 8;
      byte[] packed = new byte[stride * height];
      int[] pixels = new int[width];
      for (int y = 0; y < height; y++) {
        bitmap.getPixels(pixels, 0, width, 0, y, width, 1);
        for (int x = 0; x < width; x++) {
          if (Color.red(pixels[x]) < 128) packed[y * stride + x / 8] |= (byte) (0x80 >>> (x % 8));
        }
      }
      writeRaster(out, width, height, packed);
    } finally {
      bitmap.recycle();
    }
  }

  static void writeRaster(ByteArrayOutputStream out, int width, int height, byte[] packed) {
    if (width <= 0 || width % 8 != 0 || width > 576 || height <= 0
        || (long) (width / 8) * height != packed.length || packed.length > 65525) {
      throw new IllegalArgumentException("Invalid comparison raster dimensions.");
    }
    bytes(out, new byte[]{GS, '(', 'L'});
    word(out, packed.length + 10);
    // Function 112, monochrome, unscaled, color 1.
    bytes(out, new byte[]{48, 112, 48, 1, 1, 49});
    word(out, width);
    word(out, height);
    bytes(out, packed);
    // Function 50 prints the buffer and returns to the beginning of the line.
    bytes(out, new byte[]{GS, '(', 'L', 2, 0, 48, 50});
  }

  private static void word(ByteArrayOutputStream out, int value) {
    out.write(value & 0xff);
    out.write(value >>> 8);
  }

  static void reset(ByteArrayOutputStream out) {
    EscPosTypography.reverse(out, false);
    EscPosTypography.size(out, 0);
    EscPosTypography.fontA(out);
    cmd(out, ESC, 'E', 0);
    cmd(out, ESC, 'a', 0);
    out.write(ESC);
    out.write('2');
  }

  private static void cmd(ByteArrayOutputStream out, int first, int second, int third) {
    EscPosTypography.command(out, first, second, third);
  }

  private static void bytes(ByteArrayOutputStream out, byte[] bytes) {
    out.write(bytes, 0, bytes.length);
  }

  private static void line(ByteArrayOutputStream out, String text) {
    bytes(out, text.getBytes(StandardCharsets.US_ASCII));
    out.write('\n');
  }
}
