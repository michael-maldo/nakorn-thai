package au.com.nakornthai.notification.orderconfirmation;

import au.com.nakornthai.notification.domain.*;
import au.com.nakornthai.notification.infrastructure.NotificationDeliveryJpaEntity;
import au.com.nakornthai.ordering.infrastructure.*;
import au.com.nakornthai.restaurant.infrastructure.RestaurantSettingsJpaEntity;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={"PUBLIC_APP_URL=https://restaurant.example.test/","NAKORN_CREDENTIAL_MASTER_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="}) @org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc @Transactional
@EnabledIfEnvironmentVariable(named="DB_TEST_URL",matches=".+")
class OrderEmailPresentationIntegrationTest {
 @DynamicPropertySource static void db(DynamicPropertyRegistry p){
  p.add("spring.datasource.url",()->System.getenv("DB_TEST_URL"));p.add("spring.datasource.username",()->System.getenv("DB_TEST_USERNAME"));p.add("spring.datasource.password",()->System.getenv().getOrDefault("DB_TEST_PASSWORD",""));
 }
 @Autowired au.com.nakornthai.notification.infrastructure.NotificationDeliveryWorker worker;
 @Autowired au.com.nakornthai.ordering.trackorder.OrderViewTokens tokens;
 @Autowired au.com.nakornthai.ordering.trackorder.TrackOrderHandler tracking;
 @Autowired org.springframework.test.web.servlet.MockMvc mvc;
 @Autowired au.com.nakornthai.ordering.infrastructure.OrderAccessService receiptAccess;
 @Autowired EntityManager em;@Autowired JdbcTemplate jdbc;@Autowired SendOrderConfirmationHandler handler;
 @MockitoBean EmailSender email;@MockitoBean SmsSender sms;
 @MockitoBean au.com.nakornthai.restaurant.configuration.IntegrationDiagnostics diagnostics;
 @MockitoBean(name="taskScheduler") org.springframework.scheduling.TaskScheduler scheduler;
 @MockitoBean Clock clock;
 static final UUID ID=UUID.fromString("abcd1234-0000-4000-8000-000000000001");
 static final Instant PLACED=Instant.parse("2030-10-07T07:05:00Z"),PICKUP=Instant.parse("2030-10-07T07:45:00Z");
 static final ZoneId ZONE=ZoneId.of("Australia/Melbourne");
 final List<UUID> variations=new ArrayList<>(),options=new ArrayList<>();
 @BeforeEach void fixture(){
  when(clock.instant()).thenReturn(PLACED);when(clock.getZone()).thenReturn(ZoneOffset.UTC);
  var settings=em.find(RestaurantSettingsJpaEntity.class,(short)1);var fields=new HashMap<>(settings.getOperationalConfiguration());
  fields.put("orderEmail","true");fields.put("staffOrderEmail","true");fields.put("orderSms","false");fields.put("staffOrderEmailAddress","staff@example.test");settings.setOperationalConfiguration(fields);
  var order=new OrderJpaEntity();order.setId(ID);order.setTrackingHash("a".repeat(64));order.setRequestHash("b".repeat(64));order.setCustomerName("Alex Sample");order.setPhone("+61400000000");order.setEmail("alex.sample@example.test");order.setNotes("Please pack sauces separately. No cutlery, thank you.");order.setPaymentMethod("PAYPAL");order.setCreatedAt(PLACED);order.setUpdatedAt(PLACED);order.setTotalMinor(9920);
  var curry=item(order,"Green Curry","Chicken",2,2390,2640);option(curry,"Extras","Extra vegetables",1,250);option(curry,"Heat","Mild",1,0);
  var noodles=item(order,"Pad Thai","Prawns",1,2690,3290);option(noodles,"Extras","Extra prawns",2,300);
  item(order,"Jasmine Rice","Large",3,450,450);
  em.persist(order);em.flush();em.clear();
  // Current menu names/prices deliberately diverge after the historical snapshots.
  for(UUID variation:variations){jdbc.update("UPDATE menu_item_variation SET name='Current variation',price_minor=99999 WHERE id=?",variation);jdbc.update("UPDATE menu_item SET name='Current dish' WHERE id=(SELECT menu_item_id FROM menu_item_variation WHERE id=?)",variation);}
  for(UUID option:options){jdbc.update("UPDATE menu_option SET name='Current option' WHERE id=?",option);jdbc.update("UPDATE menu_item_option_price SET price_delta_minor=88888 WHERE option_id=?",option);}
 }
 OrderItemJpaEntity item(OrderJpaEntity order,String name,String variation,int quantity,long base,long unit){
  UUID category=UUID.randomUUID(),dish=UUID.randomUUID(),id=UUID.randomUUID();variations.add(id);
  jdbc.update("INSERT INTO menu_category(id,name,slug) VALUES (?,'Sample',?)",category,"sample-"+category);
  jdbc.update("INSERT INTO menu_item(id,category_id,name,slug,description,status) VALUES (?,?,?,?, 'Sample','PUBLISHED')",dish,category,name,"sample-"+dish);
  jdbc.update("INSERT INTO menu_item_variation(id,menu_item_id,name,price_minor,is_default) VALUES (?,?,?,?,true)",id,dish,variation,base);
  var item=new OrderItemJpaEntity();item.setOrder(order);item.setVariationId(id);item.setDishName(name);item.setVariationName(variation);item.setQuantity(quantity);item.setCollectionId(UUID.randomUUID());item.setCollectionName("Dinner menu");item.setCollectionSlug("dinner");item.setVariationBasePriceMinor(base);item.setUnitPriceMinor(unit);order.getItems().add(item);return item;
 }
 void option(OrderItemJpaEntity item,String groupName,String name,int quantity,long delta){
  UUID group=UUID.randomUUID(),id=UUID.randomUUID();options.add(id);
  jdbc.update("INSERT INTO menu_option_group(id,code,name,selection_type) VALUES (?,?,?,'MULTIPLE')",group,"sample-"+group,groupName);
  jdbc.update("INSERT INTO menu_option(id,option_group_id,code,name) VALUES (?,?,?,?)",id,group,"sample-"+id,name);
  UUID dish=jdbc.queryForObject("SELECT menu_item_id FROM menu_item_variation WHERE id=?",UUID.class,item.getVariationId());
  jdbc.update("INSERT INTO menu_item_option_group(menu_item_id,option_group_id,max_selections) VALUES (?,?,20)",dish,group);
  jdbc.update("INSERT INTO menu_item_option_price(menu_item_id,option_group_id,option_id,price_delta_minor) VALUES (?,?,?,?)",dish,group,id,delta);
  var option=new OrderItemOptionJpaEntity();option.setOrderItem(item);option.setOptionId(id);option.setOptionGroupName(groupName);option.setOptionName(name);option.setQuantity(quantity);option.setPriceDeltaMinor(delta);option.setCreatedAt(PLACED);item.getSelectedOptions().add(option);
 }
 void notify(NotificationType type){
  var order=em.find(OrderJpaEntity.class,ID);
  handler.handle(new SendOrderConfirmationCommand(ID,type,null,order.getEmail(),order.getCustomerName(),order.getTotalMinor(),order.getEstimatedReadyAt(),ZONE));em.flush();
 }
 List<NotificationDeliveryJpaEntity> jobs(){return em.createQuery("from NotificationDeliveryJpaEntity where orderId=:id",NotificationDeliveryJpaEntity.class).setParameter("id",ID).getResultList();}
 @Test void generatesRealQueuedEmailsFromReloadedSnapshots()throws Exception{
  notify(NotificationType.ORDER_RECEIVED);
  var order=em.find(OrderJpaEntity.class,ID);order.setStatus("ACCEPTED");order.setPaidAt(PLACED.plusSeconds(300));order.setEstimatedReadyAt(PICKUP);notify(NotificationType.ORDER_ACCEPTED);
  order.setStatus("READY");notify(NotificationType.ORDER_READY);
  order.setStatus("CANCELLED");order.setCancellationReason("The restaurant cannot fulfil this order.");notify(NotificationType.ORDER_CANCELLED);
  assertEquals(5,jobs().size());
  assertEquals(9920,order.getItems().stream().mapToLong(i->i.getUnitPriceMinor()*i.getQuantity()).sum());
  for(var item:order.getItems())assertEquals(item.getUnitPriceMinor(),item.getVariationBasePriceMinor()+item.getSelectedOptions().stream().mapToLong(o->o.getPriceDeltaMinor()*o.getQuantity()).sum());
  for(var job:jobs()){
   String body=job.getBody();
   for(String expected:List.of("ABCD1234","Alex Sample","2 x Green Curry","Chicken","1 x Pad Thai","Prawns","3 x Jasmine Rice","Large","Extra vegetables","Mild","Extra prawns","AUD 26.40","AUD 32.90","AUD 4.50","AUD 52.80","AUD 32.90","AUD 13.50","Total: AUD 99.20","Please pack sauces separately."))assertTrue(body.contains(expected),expected+" missing from "+job.getType());
   for(String secret:List.of("a".repeat(64),"b".repeat(64),"Current dish","Current variation","Current option","999.99","888.88"))assertFalse(body.contains(secret));
   assertEquals(job.getType()==NotificationType.STAFF_ORDER_RECEIVED,body.contains("alex.sample@example.test"));
   assertEquals(job.getType()==NotificationType.STAFF_ORDER_RECEIVED,body.contains("Phone: +61400000000"));
   assertTrue(body.contains("Placed: 7 Oct 2030, 6:05 PM AEDT"));assertTrue(body.contains("Payment method: PayPal"));assertTrue(body.contains("Fulfilment: Pickup"));
   assertTrue(body.contains("Unit prices include selected options."));assertTrue(body.contains("    Qty per item: 2\n    Adjustment each: AUD 3.00"));assertTrue(body.contains("Adjustment each: AUD 0.00"));
   switch(job.getType()){
    case ORDER_RECEIVED->{assertTrue(body.contains("not been accepted yet"));assertTrue(body.contains("Payment: Not recorded as paid"));assertFalse(body.contains("Estimated pickup:"));}
    case ORDER_ACCEPTED->{assertTrue(body.contains("Your order has been accepted."));assertTrue(body.contains("Estimated pickup:\n  7 Oct 2030, 6:45 PM AEDT"));assertTrue(body.contains("Payment: Paid"));}
    case ORDER_READY->{assertTrue(body.contains("233 Glenferrie Rd, Malvern"));assertTrue(body.contains("Order status: Ready"));}
    case ORDER_CANCELLED->{assertTrue(body.contains("cancellation does not automatically refund payment"));assertTrue(body.contains("Cancellation reason:\nThe restaurant cannot fulfil this order."));assertFalse(body.contains("Estimated pickup:"));}
    case STAFF_ORDER_RECEIVED->{assertTrue(body.contains("A new customer order needs review."));assertFalse(body.contains("your order"));assertTrue(body.contains("Payment: Not recorded as paid"));}
    default->fail("Unexpected sample type");
   }
   String action=job.getType()==NotificationType.STAFF_ORDER_RECEIVED?"View order":"Track your order";
   String link=job.getType()==NotificationType.STAFF_ORDER_RECEIVED?"https://restaurant.example.test/#/staff/orders?order="+ID:"https://restaurant.example.test/#/track-order?t="+tokens.forEmail(ID);
   assertTrue(body.endsWith(action+"\n"+link+"\n"));assertTrue(job.getSubject().contains("#ABCD1234"));
   assertEquals(OrderEmailHtml.render(job.getSubject(),body,action,link),job.getHtmlBody());
   assertTrue(job.getHtmlBody().contains("href=\""+link+"\""));
   String directory=System.getProperty("order.email.samples.directory");
   if(directory!=null){
    var path=Path.of(directory);Files.createDirectories(path);
    String filename=job.getType()==NotificationType.STAFF_ORDER_RECEIVED?"staff-order-received.txt":"customer-"+job.getType().name().toLowerCase(Locale.ROOT).replace('_','-')+".txt";
    Files.writeString(path.resolve(filename),"Subject: "+job.getSubject()+"\n\n"+body);
    Files.writeString(path.resolve(filename.replace(".txt",".html")),job.getHtmlBody());
   }
  }
  verifyNoInteractions(email,sms,diagnostics);
 }
 @Test void missingOptionalFieldsDoNotLeakNullOrInventPickup(){
  var order=em.find(OrderJpaEntity.class,ID);order.setEmail(null);order.setNotes("");order.setStatus("ACCEPTED");
  notify(NotificationType.ORDER_ACCEPTED);assertTrue(jobs().isEmpty());
  order.setStatus("NEW");notify(NotificationType.ORDER_RECEIVED);assertEquals(1,jobs().size());var body=jobs().getFirst().getBody();
  assertFalse(body.contains("null"));assertFalse(body.contains("Email:"));assertFalse(body.contains("Customer notes:"));assertFalse(body.contains("Estimated pickup:"));verifyNoInteractions(email,sms,diagnostics);
 }
 @Test void stableHashedEncryptedCapabilityIsReusableButCannotAuthorizeReceiptOrPayments()throws Exception{
  notify(NotificationType.ORDER_RECEIVED);String token=tokens.forEmail(ID);
  assertTrue(token.matches("[0-9a-f]{64}"));assertEquals(ID,tokens.require(token));
  var row=jdbc.queryForMap("SELECT * FROM order_view_token WHERE order_id=?",ID);
  assertEquals(au.com.nakornthai.ordering.createorder.CreateOrderHandler.hash(token),row.get("token_hash"));
  assertFalse(((String)row.get("encrypted_token")).contains(token));
  assertEquals(PLACED.plus(Duration.ofDays(7)),((java.sql.Timestamp)row.get("expires_at")).toInstant());
  when(clock.instant()).thenReturn(PLACED.plus(Duration.ofDays(6)));
  assertEquals(token,tokens.forEmail(ID));assertEquals(ID,tokens.require(token));assertEquals(ID,tokens.require(token));
  notify(NotificationType.ORDER_ACCEPTED);notify(NotificationType.ORDER_ACCEPTED);
  assertEquals(3,jobs().size());assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM order_view_token WHERE order_id=?",Integer.class,ID));
  assertEquals(row,jdbc.queryForMap("SELECT * FROM order_view_token WHERE order_id=?",ID));
  assertThrows(org.springframework.web.server.ResponseStatusException.class,()->receiptAccess.require(em.find(OrderJpaEntity.class,ID),token));
  mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/orders/"+ID).header("X-Order-Token",token)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
  mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/payments/"+ID+"/check").header("X-Order-Token",token).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
  mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/staff/orders/"+ID).header("X-Order-View-Token",token)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
 }
 @Test void invalidMissingExpiredRevokedTokensNeverGrantOrRotateAccess(){
  String token=tokens.forEmail(ID);
  for(String invalid:Arrays.asList(null,"","bad","f".repeat(64)))assertThrows(org.springframework.web.server.ResponseStatusException.class,()->tokens.require(invalid));
  when(clock.instant()).thenReturn(PLACED.plus(Duration.ofDays(7)).minusMillis(1));assertEquals(ID,tokens.require(token));
  when(clock.instant()).thenReturn(PLACED.plus(Duration.ofDays(7)));assertThrows(org.springframework.web.server.ResponseStatusException.class,()->tokens.require(token));assertNull(tokens.forEmail(ID));
  when(clock.instant()).thenReturn(PLACED.plusSeconds(1));tokens.revoke(ID);assertThrows(org.springframework.web.server.ResponseStatusException.class,()->tokens.require(token));assertNull(tokens.forEmail(ID));
 }
 @Test void currentStatusAndHistoricalSummaryExposeNoContactPaymentOrInternalIdentifiers()throws Exception{
  String token=tokens.forEmail(ID);var view=tracking.handle(token);assertEquals("NEW",view.status());assertEquals("ABCD1234",view.reference());assertEquals(9920,view.totalMinor());assertEquals(3,view.items().size());
  var curry=view.items().stream().filter(i->i.name().equals("Green Curry")).findFirst().orElseThrow();assertEquals(2,curry.quantity());assertEquals(2640,curry.unitPriceMinor());assertEquals(5280,curry.lineTotalMinor());assertEquals(2,curry.options().size());assertTrue(view.customerInstructions().contains("No cutlery"));
  var order=em.find(OrderJpaEntity.class,ID);order.setStatus("READY");order.setEstimatedReadyAt(PICKUP);order.setUpdatedAt(PLACED.plusSeconds(300));em.flush();assertEquals("READY",tracking.handle(token).status());assertEquals(PICKUP,tracking.handle(token).estimatedReadyAt());
  var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/order-tracking").header("X-Order-View-Token",token)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.financialSnapshot.baseTotalMinor").value(9920)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.financialSnapshot.holidaySurchargeMinor").value(0)).andReturn().getResponse().getContentAsString();
  for(String forbidden:List.of("Alex Sample","+61400000000","alex.sample@example.test",ID.toString(),"trackingHash","requestHash","paymentMethod","paidAt","variationId","optionId","Current dish","Current option",token))assertFalse(response.contains(forbidden),forbidden.equals(token)?"Tracking credential leaked":forbidden);
  mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/order-tracking")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
 }
 @Test void independentOrderTokensCannotSelectAnotherOrder(){
  UUID other=UUID.randomUUID();jdbc.update("INSERT INTO restaurant_order(id,tracking_hash,request_hash,customer_name,phone,notes,status,total_minor,currency,fulfilment,payment_method,created_at,updated_at,version) VALUES (?,? ,?,'Other','+61400000001','','NEW',100,'AUD','PICKUP','PAY_AT_RESTAURANT',?, ?,0)",other,"c".repeat(64),"d".repeat(64),java.sql.Timestamp.from(PLACED),java.sql.Timestamp.from(PLACED));
  String first=tokens.forEmail(ID),second=tokens.forEmail(other);assertNotEquals(first,second);assertEquals(ID,tokens.require(first));assertEquals(other,tokens.require(second));
  tokens.revoke(ID);assertEquals(other,tokens.require(second));
 }
 @Test void revocationIsStaffOnlyAndCsrfProtected()throws Exception{
  String token=tokens.forEmail(ID);String path="/api/staff/orders/"+ID+"/tracking/revoke";
  mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("kitchen").roles("BOH")).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
  mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("front").roles("FOH"))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
  mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("front").roles("FOH")).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());assertThrows(org.springframework.web.server.ResponseStatusException.class,()->tokens.require(token));
 }

 @Test void queuedLinksAndRecipientsStayCapturedAndWorkerRetriesDoNotRotateTokens(){
  notify(NotificationType.ORDER_RECEIVED);String token=tokens.forEmail(ID);var before=jdbc.queryForMap("SELECT * FROM order_view_token WHERE order_id=?",ID);
  var original=jobs().stream().filter(j->j.getType()==NotificationType.ORDER_RECEIVED).findFirst().orElseThrow();String body=original.getBody(),html=original.getHtmlBody();
  var settings=em.find(RestaurantSettingsJpaEntity.class,(short)1);var values=new HashMap<>(settings.getOperationalConfiguration());values.put("businessWebsiteUrl","https://changed.example.test/app/");values.put("staffOrderEmailAddress","changed@example.test");values.put("staffOrderEmail","false");settings.setOperationalConfiguration(values);
  notify(NotificationType.ORDER_ACCEPTED);var accepted=jobs().stream().filter(j->j.getType()==NotificationType.ORDER_ACCEPTED).findFirst().orElseThrow();assertTrue(accepted.getBody().endsWith("https://changed.example.test/app/#/track-order?t="+token+"\n"));
  doThrow(new IllegalStateException("mock temporary delivery failure")).doNothing().when(email).send(eq(original.getRecipient()),eq(original.getSubject()),eq(body),eq(html));
  worker.deliverOne(original);assertEquals(DeliveryStatus.FAILED,original.getStatus());assertNotNull(original.getNextAttemptAt());worker.deliverOne(original);assertEquals(DeliveryStatus.SENT,original.getStatus());assertEquals(2,original.getAttempts());
  assertEquals(before,jdbc.queryForMap("SELECT * FROM order_view_token WHERE order_id=?",ID));assertEquals(body,original.getBody());assertEquals(html,original.getHtmlBody());
  var staff=jobs().stream().filter(j->j.getType()==NotificationType.STAFF_ORDER_RECEIVED).findFirst().orElseThrow();assertEquals("staff@example.test",staff.getRecipient());assertTrue(staff.getBody().endsWith("https://restaurant.example.test/#/staff/orders?order="+ID+"\n"));worker.deliverOne(staff);assertEquals(DeliveryStatus.SENT,staff.getStatus());
 }

}
