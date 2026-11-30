package dev.techlabs.staffplatform.ordering.data;
import android.content.Context;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import dev.techlabs.staffplatform.ordering.monitoring.OrderMonitor;
import dev.techlabs.staffplatform.printing.*;
import dev.techlabs.staffplatform.printing.auth.*;
import dev.techlabs.staffplatform.printing.connection.AndroidPrinterConnections;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import java.util.concurrent.*;

/** Process-owned monitor: one scheduler and one authenticated identity generation. */
public final class OrdersGraph implements AutoCloseable {
  public final OrderSession identity;public final OrderMonitor monitor;public final KitchenDocketPrinter docketPrinter;
  public long heardAlertSequence;
  private final ScheduledExecutorService orders=Executors.newSingleThreadScheduledExecutor();
  private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
  private final ExecutorService printer=Executors.newSingleThreadExecutor();
  private final AutoCloseable subscription;
  public OrdersGraph(Context context,SessionManager sessions){
    identity=new OrderSession(sessions);monitor=new OrderMonitor(orders,new ApiOrderRepository(sessions,identity),identity);
    PrinterAuthorization auth=new SessionPrinterAuthorization(sessions);
    docketPrinter=new KitchenDocketService(new PrinterConfigurationRepository(context,auth),
        new AndroidPrinterConnections(context,timer,auth),printer,timer,auth);
    subscription=identity.observe(monitor::sessionChanged);monitor.sessionChanged();
  }
  @Override public void close() {
    monitor.setForeground(false);
    try { subscription.close(); } catch (Exception ignored) { }
    orders.shutdownNow(); printer.shutdownNow(); timer.shutdownNow();
  }
}
