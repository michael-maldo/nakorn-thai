package dev.techlabs.staffplatform.ordering.printing;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.UUID;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AutomaticPrintObservationDeviceTest {
  @Test public void migrationRetainsCopiesAndPreRegistrationFailureSurvivesReopen(){
    Context context=ApplicationProvider.getApplicationContext();String name="observation-"+UUID.randomUUID()+".db";
    try {
      try(SQLiteDatabase db=context.openOrCreateDatabase(name,0,null)){
        db.execSQL("CREATE TABLE batches (backend TEXT NOT NULL, order_id TEXT NOT NULL, destination TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY (backend,order_id))");
        db.execSQL("CREATE TABLE copies (backend TEXT NOT NULL, order_id TEXT NOT NULL, copy_no INTEGER NOT NULL, state TEXT NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY (backend,order_id,copy_no))");
        db.execSQL("INSERT INTO batches VALUES ('backend','existing','destination',1,1)");
        db.execSQL("INSERT INTO copies VALUES ('backend','existing',1,'SENT',1)");db.setVersion(1);
      }
      try(AutomaticPrintLedger ledger=new AutomaticPrintLedger(context,name)){
        assertEquals("SENT",ledger.state("backend","existing",1));
        ledger.recordResult("backend","missing","123",new AutomaticPrintBatchExecutor.Result(AutomaticPrintBatchExecutor.Status.FAILED_BEFORE_SEND,0),2);
      }
      try(AutomaticPrintLedger reopened=new AutomaticPrintLedger(context,name)){
        assertEquals("SENT",reopened.state("backend","existing",1));assertEquals(1,reopened.reviewItems("backend").size());
        assertTrue(reopened.reviewItems("backend").get(0).contains("123"));assertTrue(reopened.reviewItems("other").isEmpty());
      }
    } finally {context.deleteDatabase(name);}
  }
  @Test public void interruptedBatchIsVisibleWithoutAnObservation() {
    Context context = ApplicationProvider.getApplicationContext();
    String name = "interrupted-" + UUID.randomUUID() + ".db";
    try {
      try (AutomaticPrintLedger ledger = new AutomaticPrintLedger(context, name)) {
        assertTrue(ledger.register("backend", "order", "destination", 1));
        assertEquals(1, ledger.claimNext("backend", "order", 2));
      }
      try (AutomaticPrintLedger ledger = new AutomaticPrintLedger(context, name)) {
        assertEquals(1, ledger.markInterruptedUnknown(3));
        assertEquals(AutomaticPrintLedger.OUTCOME_UNKNOWN, ledger.state("backend", "order", 1));
        assertEquals(java.util.List.of("order — INCOMPLETE"), ledger.reviewItems("backend"));
        assertFalse(ledger.register("backend", "order", "destination", 4));
      }
    } finally {
      context.deleteDatabase(name);
    }
  }
}
