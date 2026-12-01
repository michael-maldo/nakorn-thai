package dev.techlabs.staffplatform.ordering.printing;

import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.printing.KitchenDocketService;
import dev.techlabs.staffplatform.printing.PrinterJobSerializer;
import dev.techlabs.staffplatform.printing.auth.PrinterAccess;
import dev.techlabs.staffplatform.printing.auth.PrinterAuthorization;
import dev.techlabs.staffplatform.printing.connection.AuthorizedPrinterConnections;
import dev.techlabs.staffplatform.printing.connection.PrinterConnection;
import dev.techlabs.staffplatform.printing.connection.PrinterConnectionManager;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.driver.EscPosPrinterDriver;
import dev.techlabs.staffplatform.printing.driver.PrinterDriver;
import dev.techlabs.staffplatform.printing.driver.PrinterDriverRegistry;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import dev.techlabs.staffplatform.printing.formatting.DetailedPickupDocketFormatter;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static dev.techlabs.staffplatform.printing.auth.PrinterAuthorization.Operation.*;

/** Unconnected batch worker. The caller must supply a stable backend identity and eligible snapshot. */
public final class AutomaticPrintBatchExecutor {
  public interface Journal {
    boolean register(String backend,String orderId,String destination,long now);
    int claimNext(String backend,String orderId,long now);
    boolean finish(String backend,String orderId,int copy,String state,long now);
  }
  public enum CopyRole { FOH, KITCHEN }
  public interface Formatter { byte[] format(PrinterProfile profile,Order order,CopyRole role); }

  public static byte[] formatCopy(PrinterProfile profile, Order order, CopyRole role) {
    return role == CopyRole.FOH ? DetailedPickupDocketFormatter.formatFoh(profile, order)
        : DetailedPickupDocketFormatter.formatKitchen(profile, order);
  }
  public interface Preflight { void check() throws java.io.IOException; }
  public enum Status { SENT, DUPLICATE, FAILED_BEFORE_SEND, PARTIAL, OUTCOME_UNKNOWN, JOURNAL_ERROR }
  public enum FailureReason { NONE, AUTHORIZATION, INTERRUPTED, SUBMISSION_REJECTED, TRANSPORT, JOURNAL, OTHER }
  public static final class Result {
    public final Status status; public final int copy, sentCopies; public final boolean registered, registrationUncertain; public final FailureReason failureReason;
    Result(Status status,int copy) { this(status,copy,0,false); }
    Result(Status status,int copy,int sentCopies,boolean registered) {
      this(status,copy,sentCopies,registered,false);
    }
    Result(Status status,int copy,int sentCopies,boolean registered,boolean registrationUncertain) {
      this(status,copy,sentCopies,registered,registrationUncertain,
          status==Status.JOURNAL_ERROR?FailureReason.JOURNAL:
          status==Status.SENT||status==Status.DUPLICATE?FailureReason.NONE:FailureReason.OTHER);
    }
    Result(Status status,int copy,int sentCopies,boolean registered,boolean registrationUncertain,FailureReason failureReason) {
      this.status=status; this.copy=copy; this.sentCopies=sentCopies; this.registered=registered; this.registrationUncertain=registrationUncertain; this.failureReason=failureReason;
    }
  }
  private final Journal journal;
  private final PrinterConfigurationRepository profiles;
  private final PrinterConnectionManager connections;
  private final PrinterAuthorization authorization;
  private final Executor executor;
  private final ScheduledExecutorService timer;
  private final Formatter formatter;

  public AutomaticPrintBatchExecutor(AutomaticPrintLedger ledger, PrinterConfigurationRepository profiles,
      PrinterConnectionManager connections, PrinterAuthorization authorization, Executor executor,
      ScheduledExecutorService timer) {
    this(new Journal() {
      public boolean register(String b,String o,String d,long n){return ledger.register(b,o,d,n);}
      public int claimNext(String b,String o,long n){return ledger.claimNext(b,o,n);}
      public boolean finish(String b,String o,int c,String s,long n){return ledger.finish(b,o,c,s,n);}
    },profiles,connections,authorization,executor,timer,AutomaticPrintBatchExecutor::formatCopy);
  }
  public AutomaticPrintBatchExecutor(Journal journal, PrinterConfigurationRepository profiles,
      PrinterConnectionManager connections, PrinterAuthorization authorization, Executor executor,
      ScheduledExecutorService timer, Formatter formatter) {
    this.journal=journal;this.profiles=profiles;
    this.connections=new AuthorizedPrinterConnections(connections,authorization);
    this.authorization=authorization;this.executor=executor;this.timer=timer;this.formatter=formatter;
  }

  /** Captures the requesting session before scheduling. No automatic retries occur. */
  public void execute(String backend, Order order, String pickupMinutes, Consumer<Result> callback) {
    executeForSession(backend,order,pickupMinutes,null,callback);
  }

  /** When supplied, expectedSession binds the queued request to the source incarnation. */
  public void executeForSession(String backend, Order order, String pickupMinutes, String expectedSession, Consumer<Result> callback) {
    executeForSession(backend,order,pickupMinutes,expectedSession,()->{},callback);
  }
  public void executeForSession(String backend, Order order, String pickupMinutes, String expectedSession, Preflight preflight, Consumer<Result> callback) {
    final PrinterAccess.Lease lease;
    try { lease=PrinterAccess.acquire(authorization,CONNECT,PRINT);
      if(expectedSession!=null && !lease.belongsTo(expectedSession)) throw new SecurityException(PrinterAccess.DENIED); }
    catch (SecurityException denied) { callback.accept(new Result(Status.FAILED_BEFORE_SEND,0,0,false,false,FailureReason.AUTHORIZATION)); return; }
    catch (RuntimeException failed) { callback.accept(new Result(Status.FAILED_BEFORE_SEND,0)); return; }
    try { executor.execute(() -> callback.accept(run(backend,order,lease,preflight))); }
    catch (RejectedExecutionException stopped) { callback.accept(new Result(Status.FAILED_BEFORE_SEND,0,0,false,false,FailureReason.SUBMISSION_REJECTED)); }
  }
  private static FailureReason reason(Exception failure) {
    if (failure instanceof InterruptedException || Thread.currentThread().isInterrupted()) return FailureReason.INTERRUPTED;
    if (failure instanceof SecurityException) return FailureReason.AUTHORIZATION;
    if (failure instanceof RejectedExecutionException) return FailureReason.SUBMISSION_REJECTED;
    if (failure instanceof java.io.IOException) return FailureReason.TRANSPORT;
    return FailureReason.OTHER;
  }
  private Result run(String backend,Order order,PrinterAccess.Lease lease,Preflight preflight) {
    int copy=0, sent=0; boolean sending=false, registered=false;
    try {
      lease.check();
      if (order==null || order.id==null || backend==null || backend.trim().isEmpty())
        return new Result(Status.FAILED_BEFORE_SEND,0);
      PrinterProfile profile=KitchenDocketService.selectKitchenProfile(profiles).copy();
      try(PrinterJobSerializer.Ownership owner=PrinterJobSerializer.process().acquire(profile)) {
        lease.check();
        PrinterDriver driver=new PrinterDriverRegistry().get(profile.driver);
        if (!"LAN".equals(profile.type) || !(driver instanceof EscPosPrinterDriver) || !driver.canPrint(profile))
          return new Result(Status.FAILED_BEFORE_SEND,0);
        preflight.check();
        lease.check();
        // A previously registered batch is never resumed by this entry point.
        final boolean inserted;
        try { inserted=journal.register(backend,order.id,owner.endpoint,System.currentTimeMillis()); }
        catch (RuntimeException failure) { return new Result(Status.JOURNAL_ERROR,0,0,false,true); }
        if (!inserted) return new Result(Status.DUPLICATE,0,0,true);
        registered=true;
        // Copy ordinals identify the role for this batch. Historical rows remain duplicate guards.
        byte[] foh = formatter.format(profile,order,CopyRole.FOH).clone();
        byte[] kitchen = formatter.format(profile,order,CopyRole.KITCHEN).clone();
        for (int expected=1;expected<=AutomaticPrintLedger.AUTOMATIC_DOCKET_COPY_COUNT;expected++) {
          if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
          lease.check();
          try { copy=journal.claimNext(backend,order.id,System.currentTimeMillis()); }
          catch (RuntimeException failure) { return new Result(Status.JOURNAL_ERROR,expected,sent,true); }
          if(copy!=expected) return new Result(Status.JOURNAL_ERROR,copy,sent,registered);
          sending=false;
          try {
            lease.check();
            try(PrinterConnection connection=connections.open(profile.copy())) {
              ScheduledFuture<?> deadline=timer.schedule(() -> {try {connection.close();} catch(Exception ignored){}},8000,TimeUnit.MILLISECONDS);
              try {
                lease.check();
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                sending=true;connection.send((copy == 1 ? foh : kitchen).clone());
              }
              finally {deadline.cancel(false);}
            }
          } catch(Exception failure) {
            if(failure instanceof InterruptedException)Thread.currentThread().interrupt();
            String state=sending?AutomaticPrintLedger.OUTCOME_UNKNOWN:AutomaticPrintLedger.FAILED_BEFORE_SEND;
            try {if(!journal.finish(backend,order.id,copy,state,System.currentTimeMillis()))return new Result(Status.JOURNAL_ERROR,copy,sent,registered);}
            catch(RuntimeException failedJournal){return new Result(Status.JOURNAL_ERROR,copy,sent,registered);}
            return new Result(sending?Status.OUTCOME_UNKNOWN:(sent>0?Status.PARTIAL:Status.FAILED_BEFORE_SEND),copy,sent,registered,false,reason(failure));
          }
          // A failed journal write leaves IN_PROGRESS as conservative durable evidence.
          if(!journal.finish(backend,order.id,copy,AutomaticPrintLedger.SENT,System.currentTimeMillis()))
            return new Result(Status.JOURNAL_ERROR,copy,sent,registered);
          sent++; copy=0;
        }
        return new Result(Status.SENT,AutomaticPrintLedger.AUTOMATIC_DOCKET_COPY_COUNT,sent,true);
      }
    } catch(InterruptedException interrupted) {
      Thread.currentThread().interrupt();return new Result(sent>0?Status.PARTIAL:Status.FAILED_BEFORE_SEND,copy,sent,registered,false,FailureReason.INTERRUPTED);
    } catch(Exception failure) {
      return new Result(copy>0?Status.JOURNAL_ERROR:(sent>0?Status.PARTIAL:Status.FAILED_BEFORE_SEND),copy,sent,registered,false,copy>0?FailureReason.JOURNAL:reason(failure));
    }
  }
}
