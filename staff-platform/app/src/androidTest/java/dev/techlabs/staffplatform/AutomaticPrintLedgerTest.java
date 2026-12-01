package dev.techlabs.staffplatform;

import static org.junit.Assert.*;
import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.ordering.printing.AutomaticPrintLedger;
import java.util.UUID;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class AutomaticPrintLedgerTest {
  @Test public void ledgerPersistsAndNeverAutomaticallyReclaimsUncertainCopy() {
    Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
    String name="automatic-print-test-"+UUID.randomUUID()+".db";
    try {
      try(AutomaticPrintLedger ledger=new AutomaticPrintLedger(context,name)) {
        assertTrue(ledger.register("isolated-backend","order-1","printer-id",1));
        assertFalse(ledger.register("isolated-backend","order-1","printer-id",2));
        assertEquals(1,ledger.claimNext("isolated-backend","order-1",3));
        assertEquals(0,ledger.claimNext("isolated-backend","order-1",4));
        assertTrue(ledger.finish("isolated-backend","order-1",1,AutomaticPrintLedger.SENT,5));
        assertEquals(2,ledger.claimNext("isolated-backend","order-1",6));
      }
      try(AutomaticPrintLedger reopened=new AutomaticPrintLedger(context,name)) {
        assertEquals(1,reopened.markInterruptedUnknown(7));
        assertEquals(AutomaticPrintLedger.SENT,reopened.state("isolated-backend","order-1",1));
        assertEquals(AutomaticPrintLedger.OUTCOME_UNKNOWN,reopened.state("isolated-backend","order-1",2));
        assertEquals(AutomaticPrintLedger.QUEUED,reopened.state("isolated-backend","order-1",3));
        assertEquals(0,reopened.claimNext("isolated-backend","order-1",8));
        assertFalse(reopened.register("isolated-backend","order-1","other-printer",9));
        assertTrue(reopened.resolve("isolated-backend","order-1",2,true,10));
        assertEquals(AutomaticPrintLedger.OPERATOR_CONFIRMED,reopened.state("isolated-backend","order-1",2));
        assertEquals(3,reopened.claimNext("isolated-backend","order-1",11));
        assertTrue(reopened.finish("isolated-backend","order-1",3,AutomaticPrintLedger.FAILED_BEFORE_SEND,12));
        assertEquals(0,reopened.claimNext("isolated-backend","order-1",13));
        assertTrue(reopened.resolve("isolated-backend","order-1",3,false,14));
        assertEquals(3,reopened.claimNext("isolated-backend","order-1",15));
      }
    } finally { context.deleteDatabase(name); }
  }
}
