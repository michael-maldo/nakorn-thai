package dev.techlabs.staffplatform.ordering.printing;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * Durable automatic-print bookkeeping. This class does not submit printer jobs.
 * Callers must supply stable backend and order identifiers, never credentials or order contents.
 */
public final class AutomaticPrintLedger extends SQLiteOpenHelper {
  public static final int AUTOMATIC_DOCKET_COPY_COUNT = 3;
  public static final String QUEUED="QUEUED", IN_PROGRESS="IN_PROGRESS", SENT="SENT",
      FAILED_BEFORE_SEND="FAILED_BEFORE_SEND", OUTCOME_UNKNOWN="OUTCOME_UNKNOWN",
      OPERATOR_CONFIRMED="OPERATOR_CONFIRMED";

  public AutomaticPrintLedger(Context context) {
    super(context,"automatic_print_ledger.db",null,2);
  }
  /** Allows isolated durable databases in instrumentation tests. */
  public AutomaticPrintLedger(Context context,String databaseName) {
    super(context,databaseName,null,2);
  }
  @Override public void onConfigure(SQLiteDatabase db) {
    super.onConfigure(db); db.setForeignKeyConstraintsEnabled(true);
  }
  @Override public void onCreate(SQLiteDatabase db) {
    db.execSQL("CREATE TABLE batches (backend TEXT NOT NULL, order_id TEXT NOT NULL,"
        +" destination TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,"
        +" PRIMARY KEY (backend,order_id))");
    db.execSQL("CREATE TABLE copies (backend TEXT NOT NULL, order_id TEXT NOT NULL,"
        +" copy_no INTEGER NOT NULL CHECK(copy_no BETWEEN 1 AND 3),"
        +" state TEXT NOT NULL CHECK(state IN ('QUEUED','IN_PROGRESS','SENT','FAILED_BEFORE_SEND','OUTCOME_UNKNOWN','OPERATOR_CONFIRMED')),"
        +" updated_at INTEGER NOT NULL, PRIMARY KEY(backend,order_id,copy_no),"
        +" FOREIGN KEY(backend,order_id) REFERENCES batches(backend,order_id) ON DELETE CASCADE)");
    createObservations(db);
  }
  private static void createObservations(SQLiteDatabase db) {
    db.execSQL("CREATE TABLE print_observations (backend TEXT NOT NULL, order_id TEXT NOT NULL, reference TEXT, status TEXT NOT NULL, reason TEXT NOT NULL, sent INTEGER NOT NULL, copy_no INTEGER NOT NULL, registered INTEGER NOT NULL, registration_uncertain INTEGER NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY (backend,order_id))");
  }
  @Override public void onUpgrade(SQLiteDatabase db,int from,int to) {
    if(from==1 && to==2){createObservations(db);return;}
    throw new IllegalStateException("No ledger migration defined");
  }
  public void recordResult(String backend,String orderId,String reference,AutomaticPrintBatchExecutor.Result result,long now){
    require(backend);require(orderId);ContentValues v=new ContentValues();
    v.put("backend",backend);v.put("order_id",orderId);v.put("reference",reference);v.put("status",result.status.name());v.put("reason",result.failureReason.name());
    v.put("sent",result.sentCopies);v.put("copy_no",result.copy);v.put("registered",result.registered?1:0);v.put("registration_uncertain",result.registrationUncertain?1:0);v.put("updated_at",now);
    if(getWritableDatabase().insertWithOnConflict("print_observations",null,v,SQLiteDatabase.CONFLICT_REPLACE)==-1)throw new IllegalStateException("Unable to save print result");
  }
  public java.util.List<String> reviewItems(String backend){
    require(backend);java.util.List<String> items=new java.util.ArrayList<>();
    String query = "SELECT order_id, reference, status FROM print_observations"
        + " WHERE backend = ? AND status <> 'SENT'"
        + " UNION ALL"
        + " SELECT c.order_id, o.reference, 'INCOMPLETE' FROM copies c"
        + " LEFT JOIN print_observations o ON c.backend = o.backend AND c.order_id = o.order_id"
        + " WHERE c.backend = ? AND c.state NOT IN ('SENT', 'OPERATOR_CONFIRMED')"
        + " AND (o.status IS NULL OR o.status = 'SENT')"
        + " GROUP BY c.order_id, o.reference";
    try (Cursor cursor = getReadableDatabase().rawQuery(query, new String[]{backend, backend})) {
      while (cursor.moveToNext()) {
        String reference = cursor.getString(1);
        items.add((reference == null || reference.isBlank() ? cursor.getString(0) : reference)
            + " — " + cursor.getString(2));
      }
    }
    return items;
  }
  /** Atomic insert; false means this order has already been registered. */
  public boolean register(String backend,String orderId,String destination,long now) {
    require(backend);require(orderId);require(destination);
    SQLiteDatabase db=getWritableDatabase(); db.beginTransaction();
    try {
      ContentValues batch=new ContentValues();batch.put("backend",backend);batch.put("order_id",orderId);
      batch.put("destination",destination);batch.put("created_at",now);batch.put("updated_at",now);
      if(db.insertWithOnConflict("batches",null,batch,SQLiteDatabase.CONFLICT_IGNORE)==-1) {
        db.setTransactionSuccessful();return false;
      }
      for(int number=1;number<=AUTOMATIC_DOCKET_COPY_COUNT;number++) {
        ContentValues copy=new ContentValues();copy.put("backend",backend);copy.put("order_id",orderId);
        copy.put("copy_no",number);copy.put("state",QUEUED);copy.put("updated_at",now);
        db.insertOrThrow("copies",null,copy);
      }
      db.setTransactionSuccessful();return true;
    } finally {db.endTransaction();}
  }
  /**
   * Atomically claims only the first eligible queued copy. Earlier copies must be SENT;
   * failed and uncertain copies halt the batch rather than being retried.
   */
  public int claimNext(String backend,String orderId,long now) {
    require(backend);require(orderId);SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
    try {
      int number=0;
      try(Cursor c=db.rawQuery("SELECT copy_no,state FROM copies WHERE backend=? AND order_id=? ORDER BY copy_no",
          new String[]{backend,orderId})) {
        while(c.moveToNext()) {
          String state=c.getString(1);
          if(SENT.equals(state)||OPERATOR_CONFIRMED.equals(state))continue;
          if(QUEUED.equals(state))number=c.getInt(0);
          break;
        }
      }
      if(number>0) {
        ContentValues v=new ContentValues();v.put("state",IN_PROGRESS);v.put("updated_at",now);
        int updated=db.update("copies",v,"backend=? AND order_id=? AND copy_no=? AND state=?",
            new String[]{backend,orderId,Integer.toString(number),QUEUED});
        if(updated!=1)number=0;
      }
      db.setTransactionSuccessful();return number;
    } finally {db.endTransaction();}
  }
  /** Completion is accepted only for a previously claimed copy. */
  public boolean finish(String backend,String orderId,int number,String result,long now) {
    require(backend);require(orderId);
    if(number<1 || number>AUTOMATIC_DOCKET_COPY_COUNT
        || !(SENT.equals(result)||FAILED_BEFORE_SEND.equals(result)||OUTCOME_UNKNOWN.equals(result)))
      throw new IllegalArgumentException("Invalid copy outcome");
    ContentValues v=new ContentValues();v.put("state",result);v.put("updated_at",now);
    return getWritableDatabase().update("copies",v,
        "backend=? AND order_id=? AND copy_no=? AND state=?",
        new String[]{backend,orderId,Integer.toString(number),IN_PROGRESS})==1;
  }
  /** Explicit operator action: either acknowledge an observed copy or authorize one retry. */
  public boolean resolve(String backend,String orderId,int number,boolean physicallyObserved,long now) {
    require(backend);require(orderId);
    if(number<1 || number>AUTOMATIC_DOCKET_COPY_COUNT)
      throw new IllegalArgumentException("Invalid copy number");
    ContentValues v=new ContentValues();
    v.put("state",physicallyObserved?OPERATOR_CONFIRMED:QUEUED);v.put("updated_at",now);
    String where=physicallyObserved?"state=?":"state IN (?,?)";
    String[] args=physicallyObserved
        ? new String[]{backend,orderId,Integer.toString(number),OUTCOME_UNKNOWN}
        : new String[]{backend,orderId,Integer.toString(number),OUTCOME_UNKNOWN,FAILED_BEFORE_SEND};
    return getWritableDatabase().update("copies",v,
        "backend=? AND order_id=? AND copy_no=? AND "+where,args)==1;
  }
  /** Called only during exclusive startup recovery, before any new printer workers start. */
  public int markInterruptedUnknown(long now) {
    ContentValues v=new ContentValues();v.put("state",OUTCOME_UNKNOWN);v.put("updated_at",now);
    return getWritableDatabase().update("copies",v,"state=?",new String[]{IN_PROGRESS});
  }
  public String state(String backend,String orderId,int number) {
    try(Cursor c=getReadableDatabase().rawQuery(
        "SELECT state FROM copies WHERE backend=? AND order_id=? AND copy_no=?",
        new String[]{backend,orderId,Integer.toString(number)})) {
      return c.moveToFirst()?c.getString(0):null;
    }
  }
  private static void require(String value) {
    if(value==null||value.trim().isEmpty())throw new IllegalArgumentException("Stable identifier required");
  }
}
