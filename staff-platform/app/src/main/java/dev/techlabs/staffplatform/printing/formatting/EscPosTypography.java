package dev.techlabs.staffplatform.printing.formatting;

import java.io.ByteArrayOutputStream;

/** Epson commands shared by the calibration and explicitly confirmed enhanced docket. */
final class EscPosTypography {
  static final int DOUBLE_HEIGHT = 0x01;
  static final int DOUBLE_WIDTH = 0x10;

  private EscPosTypography() {}
  static void fontA(ByteArrayOutputStream out) { command(out,0x1b,'M',0); }
  static void size(ByteArrayOutputStream out,int value) { command(out,0x1d,'!',value); }
  static void reverse(ByteArrayOutputStream out,boolean enabled) { command(out,0x1d,'B',enabled?1:0); }
  static void command(ByteArrayOutputStream out,int a,int b,int c) {out.write(a);out.write(b);out.write(c);}
}
