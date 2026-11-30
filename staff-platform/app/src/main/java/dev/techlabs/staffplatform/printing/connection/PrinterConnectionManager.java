package dev.techlabs.staffplatform.printing.connection;

import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.IOException;

public interface PrinterConnectionManager {
  PrinterConnection open(PrinterProfile profile) throws IOException;
}
