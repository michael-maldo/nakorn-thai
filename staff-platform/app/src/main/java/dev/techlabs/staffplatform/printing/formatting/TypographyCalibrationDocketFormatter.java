package dev.techlabs.staffplatform.printing.formatting;

import dev.techlabs.staffplatform.printing.driver.EscPosPrinterDriver;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Explicitly confirmed Epson TM-m30II diagnostic. Never used for production orders. */
public final class TypographyCalibrationDocketFormatter {
  private static final int ESC=0x1b, GS=0x1d;
  private TypographyCalibrationDocketFormatter() {}

  public static byte[] format(PrinterProfile profile, Instant now, boolean modelConfirmed) {
    if(!modelConfirmed)throw new IllegalArgumentException("Confirm the selected printer is an Epson TM-m30II.");
    if(profile==null || now==null || !new EscPosPrinterDriver().canPrint(profile))
      throw new IllegalArgumentException("An enabled, confirmed ESC/POS profile is required.");
    profile.validate();
    int width=profile.paperWidth==80?48:32;
    int conservative=profile.paperWidth==80?42:32;
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    cmd2(out,ESC,'@');
    line(out,"STAFFPLATFORM");
    line(out,"PRINTER TYPOGRAPHY CALIBRATION");
    line(out,"DIAGNOSTIC - NOT CUSTOMER ORDER");
    line(out,"Epson TM-m30II");line(out,"Model confirmed by operator");
    line(out,"Paper: "+profile.paperWidth+" mm; columns: "+width);
    line(out,DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm z",Locale.ROOT)
        .withZone(ZoneId.of(profile.timezone)).format(now));
    line(out,"");
    line(out,"00 / 01 DEFAULT");
    line(out,"D0 - Printer default");
    line(out,"Yellow Curry AU$29.90");
    line(out,"");
    line(out,"02 NATIVE FONTS");
    int[] fonts={0,1,2,97,98};
    String[] names={"F1 - Font A","F2 - Font B","F3 - Font C","F4 - Special Font A","F5 - Special Font B"};
    for(int i=0;i<fonts.length;i++){
      reset(out);line(out,names[i]);cmd(out,ESC,'M',fonts[i]);
      line(out,"Yellow Curry AU$29.90");
    }
    reset(out);line(out,"");line(out,"03 CHARACTER SIZES");
    int[] sizes={0,0,1,1,EscPosTypography.DOUBLE_WIDTH,17};boolean[] bold={false,true,false,true,true,true};
    String[] names2={"A1 - Normal regular","A2 - Normal bold","A3 - Double height regular",
        "A4 - Double height bold","A5 - Double width bold","A6 - Double width+height bold"};
    for(int i=0;i<sizes.length;i++){
      reset(out);line(out,names2[i]);cmd(out,GS,'!',sizes[i]);cmd(out,ESC,'E',bold[i]?1:0);
      line(out,"Yellow Curry");reset(out);line(out,"");
    }
    line(out,"04 ORDER ITEM");
    String[] labels={"I1 - Existing production","I2 - Bold normal","I3 - Bold double height","I4 - Bold 2x width+height"};
    for(int i=0;i<4;i++) {
      reset(out);line(out,labels[i]);int columns=i==3?conservative/2:conservative;
      cmd(out,GS,'!',i==2?EscPosTypography.DOUBLE_HEIGHT:i==3?17:0);cmd(out,ESC,'E',1);
      pair(out,columns,"2 x Yellow Curry","AU$59.80");
      reset(out);line(out,"    Protein:");line(out,"    Prawns");line(out,"");
    }
    line(out,"05 TOTAL");
    for(int i=0;i<4;i++) {
      reset(out);line(out,new String[]{"T1 - Normal regular","T2 - Normal bold",
          "T3 - Double height bold","T4 - Double width+height bold"}[i]);
      cmd(out,GS,'!',i==2?1:i==3?17:0);cmd(out,ESC,'E',i==0?0:1);
      pair(out,i==3?conservative/2:conservative,"Total","AU$91.60");reset(out);
    }
    line(out,"");line(out,"06 REVERSE");
    cmd(out,GS,'B',1);line(out," WHITE TEXT ON BLACK ");cmd(out,GS,'B',0);
    line(out,"");line(out,"07 COLUMN RULERS");
    for(int count:profile.paperWidth==80?new int[]{42,48}:new int[]{32,35}) {
      reset(out);line(out,count+" columns (wrap indicates overflow)");
      StringBuilder ruler=new StringBuilder();
      for(int i=1;i<=count;i++)ruler.append(i==1?'[':i==count?']':(char)('0'+i%10));
      line(out,ruler.toString());
    }
    reset(out);line(out,"08 RESET");line(out,"Normal text restored.");line(out,"End of calibration.");
    line(out,"");out.write(GS);out.write('V');out.write('B');out.write(0);
    return out.toByteArray();
  }
  private static void pair(ByteArrayOutputStream out,int width,String left,String right){
    if(left.length()+right.length()+1>width){line(out,left);line(out,right);return;}
    StringBuilder b=new StringBuilder(left);while(b.length()<width-right.length())b.append(' ');
    line(out,b+right);
  }
  private static void reset(ByteArrayOutputStream out) {
    cmd(out,GS,'B',0);cmd(out,GS,'!',0);cmd(out,ESC,'E',0);cmd(out,ESC,'M',0);cmd(out,ESC,'a',0);
  }
  private static void line(ByteArrayOutputStream out,String text){
    byte[] bytes=text.getBytes(StandardCharsets.US_ASCII);out.write(bytes,0,bytes.length);out.write('\n');
  }
  private static void cmd(ByteArrayOutputStream out,int a,int b,int c){EscPosTypography.command(out,a,b,c);}
  private static void cmd2(ByteArrayOutputStream out,int a,int b){out.write(a);out.write(b);}
}
