package dev.techlabs.staffplatform.ordering.data;
import android.content.Context;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import dev.techlabs.staffplatform.ordering.monitoring.OrderMonitor;
import dev.techlabs.staffplatform.ordering.printing.*;
import dev.techlabs.staffplatform.BuildConfig;
import dev.techlabs.staffplatform.printing.*;
import dev.techlabs.staffplatform.printing.auth.*;
import dev.techlabs.staffplatform.printing.connection.AndroidPrinterConnections;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import java.util.concurrent.*;

/** Process-owned monitor: one scheduler and one authenticated identity generation. */
public final class OrdersGraph implements AutoCloseable {
  public final OrderSession identity;public final OrderMonitor monitor;public final KitchenDocketPrinter docketPrinter;
  public final AutomaticPrintCoordinator automaticPrint;
  private final AutomaticPrintLedger ledger;
  public long heardAlertSequence;
  private final ScheduledExecutorService orders=Executors.newSingleThreadScheduledExecutor();
  private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
  private final ExecutorService printer;
  private final AutoCloseable subscription;
  public OrdersGraph(Context context,SessionManager sessions){
    identity=new OrderSession(sessions);ApiOrderRepository repository=new ApiOrderRepository(sessions,identity);
    monitor=new OrderMonitor(orders,repository,identity);
    PrinterAuthorization auth=new SessionPrinterAuthorization(sessions);
    PrinterConfigurationRepository profiles=new PrinterConfigurationRepository(context,auth);
    AndroidPrinterConnections connections=new AndroidPrinterConnections(context,timer,auth);
    ledger=new AutomaticPrintLedger(context.getApplicationContext());
    printer = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>()) {
      @Override protected void terminated() {
        ledger.close();
      }
    };
    docketPrinter=new KitchenDocketService(profiles,connections,printer,timer,auth)::printFoh;
    // This runs before any batch submitted to the same serial worker.
    printer.execute(() -> ledger.markInterruptedUnknown(System.currentTimeMillis()));
    AutomaticPrintBatchExecutor automatic=new AutomaticPrintBatchExecutor(ledger,profiles,connections,auth,printer,timer);
    automaticPrint=new AutomaticPrintCoordinator(BuildConfig.API_BASE_URL,identity,automatic,ledger,printer,repository::detailForSession,orders);
    monitor.setIncomingListener(automaticPrint::accept);
    subscription=identity.observe(()->{monitor.sessionChanged();automaticPrint.sessionChanged();});monitor.sessionChanged();automaticPrint.sessionChanged();
  }
  @Override public void close() {
    monitor.setForeground(false);
    try { subscription.close(); } catch (Exception ignored) { }
    orders.shutdownNow(); printer.shutdownNow(); timer.shutdownNow();
  }
}
