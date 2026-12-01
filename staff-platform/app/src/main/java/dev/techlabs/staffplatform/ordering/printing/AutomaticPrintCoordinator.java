package dev.techlabs.staffplatform.ordering.printing;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.google.gson.Gson;
import dev.techlabs.staffplatform.ordering.data.OrderSession;
import dev.techlabs.staffplatform.ordering.model.Order;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.logging.Logger;

/** Process-owned consumer of authenticated monitor snapshots; never polls or mutates orders. */
public final class AutomaticPrintCoordinator {
  private static final Logger LOG=Logger.getLogger(AutomaticPrintCoordinator.class.getName());
  private final String backend;
  private final OrderSession identity;
  private final AutomaticPrintBatchExecutor printer;
  private final AutomaticPrintLedger ledger;
  private final Executor persistence;
  private final Executor notifications;
  public interface DetailLookup { Order load(String orderId,String session) throws IOException; }
  private final DetailLookup repository;
  private final Gson gson=new Gson();
  private final Set<String> seen=new HashSet<>(), candidates=new HashSet<>(), submitted=new HashSet<>();
  private final Map<String,AutomaticPrintBatchExecutor.Result> results=new LinkedHashMap<>();
  private final Map<String,String> references=new LinkedHashMap<>();
  private final List<String> persistedReviews=new ArrayList<>();
  private final MutableLiveData<String> message=new MutableLiveData<>();
  private long owner=-1;
  private boolean baseline, pageSaturated;
  public final LiveData<String> status=message;

  public AutomaticPrintCoordinator(String backend,OrderSession identity,AutomaticPrintBatchExecutor printer){
    this(backend,identity,printer,null,null,null,Runnable::run);
  }
  public AutomaticPrintCoordinator(String backend,OrderSession identity,AutomaticPrintBatchExecutor printer,
      AutomaticPrintLedger ledger,Executor persistence,DetailLookup repository){
    this(backend,identity,printer,ledger,persistence,repository,Runnable::run);
  }
  public AutomaticPrintCoordinator(String backend,OrderSession identity,AutomaticPrintBatchExecutor printer,
      AutomaticPrintLedger ledger,Executor persistence,DetailLookup repository,Executor notifications){
    this.backend=backend;this.identity=identity;this.printer=printer;this.ledger=ledger;
    this.persistence=persistence;this.repository=repository;this.notifications=notifications;
  }
  public void sessionChanged(){
    // SessionManager may synchronously notify listeners; do not call it under this lock.
    long generation=identity.generation();
    boolean authenticated;
    try {identity.key(generation);authenticated=true;}catch(IOException denied){authenticated=false;}
    synchronized(this){
      if(owner==generation)return;
      owner=generation;baseline=false;pageSaturated=false;seen.clear();candidates.clear();
      submitted.clear();results.clear();references.clear();persistedReviews.clear();message.postValue("");
    }
    if(authenticated)refreshPersisted(generation);
  }
  /** Called only for successful authenticated snapshots; all networking stays on printer worker. */
  public void accept(List<Order> orders,long generation){
    final String session;
    try{session=identity.key(generation);}catch(IOException invalid){return;}
    sessionChanged();
    List<Order> toSubmit=new ArrayList<>();
    synchronized(this){
      if(owner!=generation || orders==null)return;
      // A full backend page is incomplete. Rebaseline when the queue becomes smaller.
      if(orders.size()>=200){baseline=false;seen.clear();candidates.clear();
        if(!pageSaturated)message.postValue("Order queue is full; automatic printing paused. Review Orders.");
        pageSaturated=true;return;
      }
      if(pageSaturated){pageSaturated=false;if(results.isEmpty()&&persistedReviews.isEmpty())message.postValue("");else publishStatus();}
      for(Order order:orders){
        if(order==null||order.id==null||order.id.trim().isEmpty())continue;
        boolean fresh=!seen.contains(order.id);
        if(baseline && fresh && "NEW".equals(order.status)){
          candidates.add(order.id);LOG.info("Incoming order detected: "+order.id);
        }
        seen.add(order.id);
        if(!"NEW".equals(order.status)){candidates.remove(order.id);continue;}
        if(!candidates.contains(order.id)||submitted.contains(order.id)||order.needsPayment()||!hasDocketLines(order))continue;
        final Order snapshot;
        try{snapshot=gson.fromJson(gson.toJson(order),Order.class);}catch(RuntimeException invalid){continue;}
        submitted.add(order.id);candidates.remove(order.id);references.put(order.id,order.reference);
        toSubmit.add(snapshot);
      }
      baseline=true;
    }
    for(Order snapshot:toSubmit){
      final String id=snapshot.id, reference=snapshot.reference;
      LOG.info("Automatic docket submitted for order "+id);
      printer.executeForSession(backend,snapshot,null,session,()->{
        if(repository!=null){
          Order current=repository.load(id,session);
          if(current==null || !id.equals(current.id) || "CANCELLED".equals(current.status) || current.needsPayment() || !hasDocketLines(current))
            throw new IllegalStateException("Order no longer eligible for automatic printing");
        }
      },result->{try{notifications.execute(()->completed(id,reference,generation,result));}
        catch(RejectedExecutionException stopped){LOG.warning("Unable to deliver automatic docket result for order "+id);}});
    }
  }
  private static boolean hasDocketLines(Order order) {
    return (order.items != null && !order.items.isEmpty()) || !order.comboLines().isEmpty();
  }

  private void completed(String id,String reference,long generation,AutomaticPrintBatchExecutor.Result result){
    long current=identity.generation();
    synchronized(this){
      persistResult(id,reference,generation,result);
      if(owner!=generation||current!=generation)return;
      results.put(id,result);
      LOG.info("Automatic docket result for order "+id+": "+result.status+"; sent="+result.sentCopies+"; reason="+result.failureReason);
      publishStatus();
    }
  }
  private void persistResult(String id,String reference,long generation,AutomaticPrintBatchExecutor.Result result){
    if(ledger==null || persistence==null)return;
    try{persistence.execute(()->{
      try{ledger.recordResult(backend,id,reference,result,System.currentTimeMillis());refreshPersistedNow(generation);}
      catch(RuntimeException failure){LOG.warning("Unable to save automatic docket result for order "+id);
        synchronized(this){if(owner==generation)message.postValue("Automatic docket review required: unable to save print status. Open Orders.");}}
    });}catch(RejectedExecutionException stopped){if(owner==generation)message.postValue("Automatic docket review required: unable to save print status. Open Orders.");}
  }
  private void refreshPersisted(long generation){
    if(ledger==null || persistence==null)return;
    try{persistence.execute(()->{try{refreshPersistedNow(generation);}catch(RuntimeException failure){
      LOG.warning("Unable to load automatic docket results");
      synchronized(this){if(owner==generation)message.postValue("Automatic docket review required: print status unavailable. Open Orders.");}
    }});}catch(RejectedExecutionException stopped){message.postValue("Automatic docket review required: print status unavailable. Open Orders.");}
  }
  private void refreshPersistedNow(long generation){
    List<String> stored=ledger.reviewItems(backend);
    notifications.execute(()->{
      long current=identity.generation();
      synchronized(this){if(owner!=generation||current!=generation)return;persistedReviews.clear();persistedReviews.addAll(stored);publishStatus();}
    });
  }
  /** Called under the coordinator lock. */
  private void publishStatus(){
    Set<String> review=new LinkedHashSet<>(persistedReviews);
    for(Map.Entry<String,AutomaticPrintBatchExecutor.Result> item:results.entrySet())if(item.getValue().status!=AutomaticPrintBatchExecutor.Status.SENT){
      String ref=references.get(item.getKey());review.add((ref==null||ref.trim().isEmpty()?item.getKey():ref)+" — "+item.getValue().status);
    }
    if(!review.isEmpty())message.postValue("Automatic docket review required: "+String.join("; ",review)+".");
    else if(!results.isEmpty())message.postValue("Automatic dockets sent — physical output not confirmed.");
  }
  public synchronized Map<String,AutomaticPrintBatchExecutor.Result> results(){return Collections.unmodifiableMap(new LinkedHashMap<>(results));}
}
