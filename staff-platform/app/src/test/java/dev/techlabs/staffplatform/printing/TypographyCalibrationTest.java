package dev.techlabs.staffplatform.printing;

import static org.junit.Assert.*;
import dev.techlabs.staffplatform.printing.auth.TestPrinterAuthorization;
import dev.techlabs.staffplatform.printing.connection.PrinterConnection;
import dev.techlabs.staffplatform.printing.diagnostics.PrinterDiagnostics;
import dev.techlabs.staffplatform.printing.formatting.TypographyCalibrationDocketFormatter;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;

public class TypographyCalibrationTest {
  private PrinterProfile profile(int width) {
    PrinterProfile p=new PrinterProfile();p.name="Synthetic";p.endpoint="192.0.2.5";
    p.driver="escpos";p.compatibilityConfirmed=true;p.paperWidth=width;return p;
  }
  private String raw(byte[] data){return new String(data,StandardCharsets.US_ASCII);}
  @Test public void confirmedOnlyAndBinaryCommandsResetWithOneCut() {
    assertThrows(IllegalArgumentException.class,()->TypographyCalibrationDocketFormatter.format(profile(80),Instant.EPOCH,false));
    byte[] data=TypographyCalibrationDocketFormatter.format(profile(80),Instant.EPOCH,true);
    String out=raw(data);
    assertTrue(out.startsWith("\u001b@"));
    for(int font:new int[]{0,1,2,97,98})assertTrue(out.contains("\u001bM"+(char)font));
    for(int size:new int[]{0,1,16,17})assertTrue(out.contains("\u001d!"+(char)size));
    assertTrue(out.contains("\u001dB\u0001 WHITE TEXT ON BLACK \n\u001dB\u0000"));
    assertTrue(out.contains("Normal text restored.\nEnd of calibration."));
    assertTrue(out.contains("\u001bM\u0000\u001ba\u0000A5 - Double width bold\n"
        + "\u001d!\u0010\u001bE\u0001Yellow Curry\n"));
    assertTrue(out.endsWith("\u001dVB\u0000"));
    assertEquals(out.indexOf("\u001dVB\u0000"),out.lastIndexOf("\u001dVB\u0000"));
    assertTrue(out.indexOf("D0 - Printer default")<out.indexOf("\u001bM"));
  }
  @Test public void correctRulersAndSampleIdentifiersForBothPaperWidths() {
    for(int width:new int[]{58,80}){
      String out=raw(TypographyCalibrationDocketFormatter.format(profile(width),Instant.EPOCH,true));
      for(String id:new String[]{"D0","F1","F2","F3","F4","F5","A1","A2","A3","A4","A5","A6","I1","I2","I3","I4","T1","T2","T3","T4"})
        assertTrue(id,out.contains(id+" -"));
      assertTrue(out.contains((width==80?"42":"32")+" columns"));
      assertTrue(out.contains((width==80?"48":"35")+" columns"));
      assertFalse(out.contains((width==80?"35":"48")+" columns"));
    }
  }
  @Test public void revocationBeforeSendPreventsCalibration() {
    ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    try {
      TestPrinterAuthorization auth=new TestPrinterAuthorization(true);
      AtomicInteger sent=new AtomicInteger();AtomicReference<String> result=new AtomicReference<>();
      PrinterDiagnostics diagnostics=new PrinterDiagnostics(p->{
        auth.revoke();
        return new PrinterConnection(){public void send(byte[] bytes){sent.incrementAndGet();}public void close(){}};
      },Runnable::run,timer,8000,auth);
      diagnostics.run(profile(80),true,true,true,()->true,s->{},result::set);
      assertEquals(0,sent.get());assertTrue(result.get().toLowerCase().contains("denied"));
    } finally {timer.shutdownNow();}
  }
  @Test public void diagnosticNeedsConfirmationAndAuthorizationBeforeOpening() {
    ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    try {
      AtomicInteger opens=new AtomicInteger(),sends=new AtomicInteger();
      AtomicReference<String> result=new AtomicReference<>();
      PrinterDiagnostics diagnostics=new PrinterDiagnostics(p->{
        opens.incrementAndGet();return new PrinterConnection(){
          public void send(byte[] b){sends.incrementAndGet();assertTrue(raw(b).contains("TYPOGRAPHY CALIBRATION"));}
          public void close(){}
        };
      },Runnable::run,timer,8000,new TestPrinterAuthorization(true));
      diagnostics.run(profile(80),true,true,false,()->true,s->{},result::set);
      assertEquals(0,opens.get());assertTrue(result.get().contains("Confirm"));
      diagnostics.run(profile(80),true,true,true,()->true,s->{},result::set);
      assertEquals(1,opens.get());assertEquals(1,sends.get());assertTrue(result.get().contains("Inspect physical"));
      PrinterDiagnostics denied=new PrinterDiagnostics(p->{fail("Unauthorized open");return null;},
          Runnable::run,timer,8000,new TestPrinterAuthorization(false));
      denied.run(profile(80),true,true,true,()->true,s->{},result::set);
      assertTrue(result.get().contains("denied"));assertEquals(1,sends.get());
    } finally {timer.shutdownNow();}
  }
}
