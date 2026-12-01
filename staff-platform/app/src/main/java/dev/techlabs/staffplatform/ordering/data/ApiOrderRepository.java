package dev.techlabs.staffplatform.ordering.data;

import com.google.gson.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import dev.techlabs.staffplatform.ordering.model.*;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/** Existing ADMIN transport; commands never automatically replay after uncertain outcomes. */
public final class ApiOrderRepository implements OrderRepository {
  private final SessionManager sessions;private final OrderSession identity;private final Gson gson=new Gson();
  public ApiOrderRepository(SessionManager sessions,OrderSession identity){this.sessions=sessions;this.identity=identity;}
  private <T>T await(CompletableFuture<T> future)throws IOException{
    try{return future.get();}
    catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Order request interrupted.",e);}
    catch(ExecutionException e){Throwable cause=e.getCause();if(cause instanceof IOException)throw (IOException)cause;throw new IOException("Unable to read orders safely. Refresh or sign in again.",cause);}
  }
  private String id(String value)throws IOException{
    try{String id=UUID.fromString(value).toString();if(!id.equals(value))throw new IllegalArgumentException();return id;}
    catch(RuntimeException bad){throw new IOException("Invalid order identifier.");}
  }
  private Order decode(JsonObject object)throws IOException{
    try{
      if(object==null||!object.has("id")||!object.has("status")||!object.has("version")
          ||!object.has("items")||!object.get("items").isJsonArray()||object.get("version").isJsonNull())throw new IllegalArgumentException();
      id(object.get("id").getAsString());
      validateComboShape(object.get("comboLines"));
      Order order=gson.fromJson(object,Order.class);
      if(order.id==null||order.status==null||order.items==null||order.version<0)throw new IllegalArgumentException();
      validateCombos(order);
      return order;
    }catch(RuntimeException | IOException e){throw new IOException("Invalid order snapshot.",e);}
  }
  private static void validateComboShape(JsonElement lines) {
    if (lines == null || lines.isJsonNull()) return;
    for (JsonElement element : lines.getAsJsonArray()) {
      JsonObject combo = element.getAsJsonObject();
      requireText(combo, "name");
      integer(combo, "quantity").intValueExact();
      integer(combo, "unitPriceMinor").longValueExact();
      integer(combo, "lineTotalMinor").longValueExact();
      for (JsonElement child : combo.getAsJsonArray("components")) {
        JsonObject component = child.getAsJsonObject();
        requireText(component, "itemName");
        requireText(component, "variationName");
        integer(component, "quantityPerCombo").intValueExact();
        integer(component, "quantity").intValueExact();
        for (JsonElement fixed : component.getAsJsonArray("options")) {
          JsonObject option = fixed.getAsJsonObject();
          requireText(option, "name");
          requireText(option, "groupName");
          integer(option, "quantityPerComponent").intValueExact();
          integer(option, "quantity").intValueExact();
        }
      }
    }
  }

  private static void requireText(JsonObject object, String field) {
    JsonElement value = object.get(field);
    if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
        || value.getAsString().trim().isEmpty())
      throw new IllegalArgumentException("Missing or invalid combination text: " + field);
  }

  private static java.math.BigDecimal integer(JsonObject object, String field) {
    JsonElement value = object.get(field);
    if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
      throw new IllegalArgumentException("Missing or invalid combination number: " + field);
    return value.getAsBigDecimal();
  }

  private void validateCombos(Order order) throws IOException {
    for (OrderCombo combo : order.comboLines()) {
      id(combo.comboId);
      if (combo.quantity < 1
          || combo.unitPriceMinor < 0 || combo.lineTotalMinor < 0 || combo.components().isEmpty())
        throw new IllegalArgumentException();
      for (OrderCombo.Component component : combo.components()) {
        id(component.componentId);
        id(component.itemId);
        id(component.variationId);
        id(component.collectionId);
        if (component.quantityPerCombo < 1
            || component.quantity != Math.multiplyExact(combo.quantity, component.quantityPerCombo))
          throw new IllegalArgumentException();
        for (OrderCombo.Option option : component.options()) {
          id(option.optionId);
          if (option.quantityPerComponent < 1
              || option.quantity != Math.multiplyExact(component.quantity, option.quantityPerComponent))
            throw new IllegalArgumentException();
        }
      }
    }
  }

  public List<Order> load()throws IOException{
    long owner=identity.generation();String key=identity.key(owner);
    return await(sessions.authorized(key,(api,bearer)->{
      JsonArray response=api.protectedArray("api/staff/foh/orders?history=false",bearer,()->key.equals(sessions.adminSessionKey())&&identity.generation()==owner);
      if(response==null)throw new IOException("Invalid order queue response.");
      List<Order> orders=new ArrayList<>();
      try{for(JsonElement item:response)orders.add(decode(item.getAsJsonObject()));}
      catch(RuntimeException invalid){throw new IOException("Invalid order snapshot.",invalid);}
      return Collections.unmodifiableList(orders);
    }));
  }
  /** Safe read bound to the incarnation that observed the incoming order. */
  public Order detailForSession(String value,String expectedKey)throws IOException{
    String orderId=id(value);
    if(expectedKey==null)throw new IOException("Session changed.");
    return await(sessions.authorized(expectedKey,(api,bearer)->decode(api.protectedJson("api/staff/orders/"+orderId,
        "api/staff/orders/csrf",bearer,null,()->expectedKey.equals(sessions.adminSessionKey())))));
  }
  public Order detail(String value)throws IOException{
    String id=id(value);long owner=identity.generation();String key=identity.key(owner);
    return await(sessions.authorized(key,(api,bearer)->decode(api.protectedJson("api/staff/orders/"+id,
        "api/staff/orders/csrf",bearer,null,()->key.equals(sessions.adminSessionKey())&&identity.generation()==owner))));
  }
  public void mutate(OrderDraft draft,long owner)throws IOException{
    String order=id(draft.orderId),key=identity.key(owner);String operation=draft.operation;
    JsonObject body=gson.toJsonTree("PAYPAL".equals(operation)?Collections.emptyMap():draft.command()).getAsJsonObject();
    try{
      await(sessions.authorized(key,(api,bearer)->{
        java.util.function.BooleanSupplier guard=()->key.equals(sessions.adminSessionKey())&&identity.generation()==owner;
        if("PAYID".equals(operation))api.protectedPost("api/staff/payments/"+order+"/payid-confirm","api/staff/orders/csrf",bearer,body,guard);
        else if("PAYPAL".equals(operation))api.protectedPost("api/staff/payments/"+order+"/check","api/staff/orders/csrf",bearer,body,guard);
        else api.protectedPatch("api/staff/orders/"+order+"/status","api/staff/orders/csrf",bearer,body,guard);
        return null;
      }));
    }catch(ApiFailure failure){throw failure;}
    catch(IOException failure){throw new ApiFailure(0,"The response was lost. Reconcile the order before another action.");}
  }
}
