package dev.techlabs.staffplatform.printing.driver;

import dev.techlabs.staffplatform.printing.model.PrinterProfile;

public interface PrinterDriver {
  dev.techlabs.staffplatform.printing.model.PrinterCapabilities capabilities();

  String id();

  String label();

  boolean canPrint(PrinterProfile p);

  byte[] testDocket(PrinterProfile p, java.time.Instant now);
}
