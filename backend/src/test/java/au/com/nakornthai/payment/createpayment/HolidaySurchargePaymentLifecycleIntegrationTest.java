package au.com.nakornthai.payment.createpayment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import au.com.nakornthai.notification.orderconfirmation.SendOrderConfirmationHandler;
import au.com.nakornthai.payment.infrastructure.PayPalPaymentProvider;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.*;

@SpringBootTest(properties={"ONLINE_ORDERING_ENABLED=true","PAYPAL_ENABLED=true","PAYPAL_ENV=sandbox",
 "PAYPAL_CLIENT_ID=test-client-id","PAYPAL_CLIENT_SECRET=test-client-secret",
 "PAYID_ENABLED=true","PAYID_IDENTIFIER=merchant@example.test","PAYID_ACCOUNT_NAME=Test",
 "nakorn.holiday-surcharge.enabled=true","nakorn.combo-ordering.enabled=true","nakorn.quotation.signing-key-base64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@AutoConfigureMockMvc @Transactional
@EnabledIfEnvironmentVariable(named="DB_TEST_URL",matches=".+")
class HolidaySurchargePaymentLifecycleIntegrationTest {
 @DynamicPropertySource static void db(DynamicPropertyRegistry p) {
  p.add("spring.datasource.url",()->System.getenv("DB_TEST_URL"));
  p.add("spring.datasource.username",()->System.getenv("DB_TEST_USERNAME"));
  p.add("spring.datasource.password",()->System.getenv("DB_TEST_PASSWORD"));
 }
 @Autowired MockMvc mvc; @Autowired JdbcTemplate jdbc; @Autowired ObjectMapper json;
 @Autowired jakarta.persistence.EntityManager em;
 @Autowired au.com.nakornthai.payment.webhook.PayPalWebhookInbox inbox;
 @MockitoBean PayPalPaymentProvider paypal;
 @MockitoBean SendOrderConfirmationHandler notifications;
 UUID order, holiday, variation, collection, verification, combo;
 final String token="a".repeat(64);

 @BeforeEach void fixture() {
  when(paypal.enabled()).thenReturn(true); when(paypal.session()).thenReturn(paypal);
  when(paypal.identity()).thenReturn("b".repeat(64)); when(paypal.validApprovalUrl(anyString())).thenReturn(true);
  when(paypal.verifyWebhook(any(),any())).thenReturn(true);
  jdbc.update("DELETE FROM restaurant_closed_date"); jdbc.update("DELETE FROM restaurant_opening_hours");
  for(int day=1;day<=7;day++){
   jdbc.update("INSERT INTO restaurant_opening_hours(id,day_of_week,opens_at,closes_at) VALUES (?,?,'00:00','12:00')",UUID.randomUUID(),day);
   jdbc.update("INSERT INTO restaurant_opening_hours(id,day_of_week,opens_at,closes_at) VALUES (?,?,'12:00','00:00')",UUID.randomUUID(),day);
  }
  holiday=UUID.randomUUID(); order=UUID.randomUUID(); verification=UUID.randomUUID(); variation=UUID.randomUUID(); collection=UUID.randomUUID();
  var category=UUID.randomUUID();var item=UUID.randomUUID();
  jdbc.update("INSERT INTO restaurant_holiday_definition(id,name,start_date,end_date,recurrence,surcharge_percentage) VALUES (?,'Payment holiday',CURRENT_DATE-1,CURRENT_DATE+1,'ONE_TIME',15.00)",holiday);
  jdbc.update("INSERT INTO menu_category(id,name,slug) VALUES (?,'Payment test',?)",category,"payment-"+category);
  jdbc.update("INSERT INTO menu_item(id,category_id,name,slug,description,status) VALUES (?,?,'Curry',?,'Fresh','PUBLISHED')",item,category,"payment-"+item);
  jdbc.update("INSERT INTO menu_item_variation(id,menu_item_id,name,price_minor,is_default) VALUES (?,?,'Standard',8550,true)",variation,item);
  jdbc.update("INSERT INTO menu_collection(id,name,slug,status) VALUES (?,'Payment test',?,'PUBLISHED')",collection,"payment-"+collection);
  jdbc.update("INSERT INTO menu_collection_item(collection_id,menu_item_id) VALUES (?,?)",collection,item);
  combo=UUID.randomUUID();
  jdbc.update("""
    INSERT INTO combo_meal(id,name,override_price_minor,active,display_order,created_at,updated_at)
    VALUES (?,'Payment Combo',8550,true,0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
    """,combo);
  jdbc.update("INSERT INTO combo_meal_component VALUES (?,?,?,?,?,2,0)",
    UUID.randomUUID(),combo,item,variation,collection);
  jdbc.update("INSERT INTO contact_verification(id,channel,destination_hash,created_at,expires_at,verified_at) VALUES (?,'SMS',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP+INTERVAL '10 minutes',CURRENT_TIMESTAMP)",verification,au.com.nakornthai.notification.domain.ContactDestination.hash("SMS:+61400000000"));
 }
 void create(String method) throws Exception { create(method, false); }
 void create(String method, boolean comboOrder) throws Exception {
  String lines="[{\"variationId\":\"%s\",\"collectionId\":\"%s\",\"quantity\":1,\"expectedUnitPriceMinor\":8550,\"selectedOptions\":[]}]".formatted(variation,collection);
  if (comboOrder) lines = "[{\"comboId\":\"%s\",\"quantity\":1}]".formatted(combo);
  String result=mvc.perform(post("/api/orders/quote").with(csrf()).contentType("application/json").content("{\"items\":"+lines+"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.totalMinor").value(9833)).andReturn().getResponse().getContentAsString();
  String quote=json.readTree(result).path("quotationToken").asText();
  String body="{\"requestId\":\"%s\",\"trackingToken\":\"%s\",\"customerName\":\"Test\",\"phone\":\"0400000000\",\"notes\":\"\",\"phoneVerificationId\":\"%s\",\"paymentMethod\":\"%s\",\"items\":%s,\"quotationToken\":\"%s\"}".formatted(order,token,verification,method,lines,quote);
  mvc.perform(post("/api/orders").with(csrf()).contentType("application/json").content(body))
   .andExpect(status().isCreated()).andExpect(jsonPath("$.totalMinor").value(9833))
   .andExpect(jsonPath("$.financialSnapshot.baseTotalMinor").value(8550))
   .andExpect(jsonPath("$.financialSnapshot.holidaySurchargeMinor").value(1283));
  em.flush(); em.clear();
  if (comboOrder) jdbc.update("DELETE FROM combo_meal WHERE id=?", combo);
 }
 JsonNode provider(String state,String amount,String currency) {
  var unit=new HashMap<String,Object>();unit.put("custom_id",order.toString());
  unit.put("amount",Map.of("currency_code",currency,"value",amount));
  if(state.equals("COMPLETED"))unit.put("payments",Map.of("captures",List.of(Map.of("id","CAP1","final_capture",true,"status","COMPLETED","amount",Map.of("currency_code",currency,"value",amount)))));
  return json.valueToTree(Map.of("id","PP123","intent","CAPTURE","status",state,"links",List.of(Map.of("rel","payer-action","href","https://www.sandbox.paypal.com/checkoutnow?token=PP123")),"purchase_units",List.of(unit)));
 }
 void start(String method) throws Exception {
  mvc.perform(post("/api/payments/"+order).with(csrf()).header("X-Order-Token",token).contentType("application/json").content("{\"method\":\""+method+"\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.totalMinor").value(9833));
 }
 void snapshot() {
  var row=jdbc.queryForMap("SELECT base_total_minor,holiday_surcharge_minor,total_minor,holiday_name,holiday_surcharge_percentage FROM restaurant_order WHERE id=?",order);
  assertEquals(8550L,((Number)row.get("base_total_minor")).longValue());
  assertEquals(1283L,((Number)row.get("holiday_surcharge_minor")).longValue());
  assertEquals(9833L,((Number)row.get("total_minor")).longValue());
  assertEquals("Payment holiday",row.get("holiday_name"));
  assertEquals(0,new java.math.BigDecimal("15.00").compareTo((java.math.BigDecimal)row.get("holiday_surcharge_percentage")));
 }
 @ParameterizedTest @ValueSource(booleans = {false, true})
 void paypalCreationCaptureAndIdempotencyUsePersistedTotal(boolean comboOrder) throws Exception {
  create("PAYPAL", comboOrder);
  jdbc.update("UPDATE restaurant_holiday_definition SET name='Renamed',active=false,surcharge_percentage=20 WHERE id=?",holiday);
  jdbc.update("DELETE FROM restaurant_holiday_definition WHERE id=?",holiday); em.clear();
  when(paypal.create(order,9833)).thenReturn(provider("CREATED","98.33","AUD"));
  start("PAYPAL"); start("PAYPAL"); verify(paypal,times(1)).create(order,9833); verify(paypal,never()).create(order,8550);
  when(paypal.details("PP123")).thenReturn(provider("APPROVED","98.33","AUD"),provider("COMPLETED","98.33","AUD"));
  when(paypal.capture("PP123",order)).thenReturn(provider("COMPLETED","98.33","AUD"));
  mvc.perform(post("/api/payments/"+order+"/check").with(csrf()).header("X-Order-Token",token))
   .andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(true)).andExpect(jsonPath("$.totalMinor").value(9833));
  em.flush(); snapshot();
  when(paypal.captureDetails("CAP1")).thenReturn(capture("98.33","AUD","COMPLETED"));
  mvc.perform(post("/api/payments/"+order+"/check").with(csrf()).header("X-Order-Token",token))
   .andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(true)).andExpect(jsonPath("$.totalMinor").value(9833));
  verify(paypal,times(1)).capture("PP123",order);
 }
 JsonNode capture(String amount,String currency,String state) {
  return json.valueToTree(Map.of("id","CAP1","final_capture",true,"status",state,"amount",Map.of("currency_code",currency,"value",amount),"supplementary_data",Map.of("related_ids",Map.of("order_id","PP123"))));
 }
 void event(String eventId,String type,String resource) throws Exception {
  String body=json.writeValueAsString(Map.of("id",eventId,"event_type",type,"resource",Map.of("id",resource)));
  mvc.perform(post("/api/payments/paypal/webhook").contentType("application/json").content(body)).andExpect(status().isNoContent());
 }
 @ParameterizedTest @ValueSource(booleans = {false, true})
 void verifiedWebhookRejectsMismatchedCaptureAndAcceptsCorrectDuplicateOnce(boolean comboOrder) throws Exception {
  create("PAYPAL", comboOrder); when(paypal.create(order,9833)).thenReturn(provider("CREATED","98.33","AUD"));start("PAYPAL");em.flush();
  when(paypal.details("PP123")).thenReturn(provider("COMPLETED","98.33","AUD"));
  when(paypal.captureDetails("CAP1")).thenReturn(capture("85.50","AUD","COMPLETED"));
  String bad="WH-"+UUID.randomUUID();event(bad,"PAYMENT.CAPTURE.COMPLETED","CAP1");assertTrue(inbox.processOne());em.flush();
  assertNull(jdbc.queryForObject("SELECT paid_at FROM restaurant_order WHERE id=?",Object.class,order));
  when(paypal.captureDetails("CAP1")).thenReturn(capture("98.33","USD","COMPLETED"));
  String wrongCurrency="WH-"+UUID.randomUUID();event(wrongCurrency,"PAYMENT.CAPTURE.COMPLETED","CAP1");assertTrue(inbox.processOne());em.flush();
  assertNull(jdbc.queryForObject("SELECT paid_at FROM restaurant_order WHERE id=?",Object.class,order));
  when(paypal.captureDetails("CAP1")).thenReturn(capture("98.33","AUD","COMPLETED"));
  String good="WH-"+UUID.randomUUID();event(good,"PAYMENT.CAPTURE.COMPLETED","CAP1");event(good,"PAYMENT.CAPTURE.COMPLETED","CAP1");
  assertTrue(inbox.processOne());em.flush();
  assertNotNull(jdbc.queryForObject("SELECT paid_at FROM restaurant_order WHERE id=?",Object.class,order));
  assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM paypal_webhook_event WHERE event_id=?",Integer.class,good));
  snapshot();
 }
 @ParameterizedTest @ValueSource(booleans = {false, true})
 void cancellationAndExternalFullRefundPreserveSnapshot(boolean comboOrder) throws Exception {
  create("PAYPAL", comboOrder);when(paypal.create(order,9833)).thenReturn(provider("CREATED","98.33","AUD"));start("PAYPAL");
  when(paypal.details("PP123")).thenReturn(provider("APPROVED","98.33","AUD"),provider("COMPLETED","98.33","AUD"));
  when(paypal.capture("PP123",order)).thenReturn(provider("COMPLETED","98.33","AUD"));
  mvc.perform(post("/api/payments/"+order+"/check").with(csrf()).header("X-Order-Token",token)).andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(true));
  em.flush();em.clear();long version=jdbc.queryForObject("SELECT version FROM restaurant_order WHERE id=?",Long.class,order);
  mvc.perform(patch("/api/staff/orders/"+order+"/status").with(user("owner").roles("ADMIN")).with(csrf()).contentType("application/json")
    .content(json.writeValueAsString(Map.of("version",version,"status","CANCELLED","reason","Customer request","paymentCollected",false))))
    .andExpect(status().isNoContent());
  em.flush();assertEquals("REQUIRED",jdbc.queryForObject("SELECT refund_status FROM restaurant_order WHERE id=?",String.class,order));
  jdbc.update("UPDATE restaurant_holiday_definition SET active=false,surcharge_percentage=20,name='Changed' WHERE id=?",holiday);
  jdbc.update("DELETE FROM restaurant_holiday_definition WHERE id=?",holiday);em.clear();snapshot();
  when(paypal.details("PP123")).thenReturn(provider("COMPLETED","98.33","AUD"));
  when(paypal.captureDetails("CAP1")).thenReturn(capture("98.33","AUD","REFUNDED"));
  when(paypal.refundDetails("RFBAD")).thenReturn(json.valueToTree(Map.of("id","RFBAD","status","COMPLETED","amount",Map.of("currency_code","AUD","value","102.60"),"links",List.of(Map.of("rel","up","href","https://api-m.sandbox.paypal.com/v2/payments/captures/CAP1")))));
  event("WH-"+UUID.randomUUID(),"PAYMENT.CAPTURE.REFUNDED","RFBAD");assertTrue(inbox.processOne());em.flush();
  assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM paypal_refund WHERE provider_refund_id='RFBAD'",Integer.class));
  when(paypal.refundDetails("RF1")).thenReturn(json.valueToTree(Map.of("id","RF1","status","COMPLETED","amount",Map.of("currency_code","AUD","value","98.33"),"links",List.of(Map.of("rel","up","href","https://api-m.sandbox.paypal.com/v2/payments/captures/CAP1")))));
  String eventId="WH-"+UUID.randomUUID();event(eventId,"PAYMENT.CAPTURE.REFUNDED","RF1");event(eventId,"PAYMENT.CAPTURE.REFUNDED","RF1");
  assertTrue(inbox.processOne());em.flush();
  assertEquals(9833L,jdbc.queryForObject("SELECT amount_minor FROM paypal_refund WHERE provider_refund_id='RF1'",Long.class));
  assertEquals("COMPLETED",jdbc.queryForObject("SELECT refund_status FROM restaurant_order WHERE id=?",String.class,order));snapshot();
 }
 @Test void postCaptureAmountMismatchNeverMarksOrderPaid() throws Exception {
  create("PAYPAL");when(paypal.create(order,9833)).thenReturn(provider("CREATED","98.33","AUD"));start("PAYPAL");
  when(paypal.details("PP123")).thenReturn(provider("APPROVED","98.33","AUD"),provider("COMPLETED","85.50","AUD"));
  when(paypal.capture("PP123",order)).thenReturn(provider("COMPLETED","85.50","AUD"));
  mvc.perform(post("/api/payments/"+order+"/check").with(csrf()).header("X-Order-Token",token)).andExpect(status().isConflict());
  verify(paypal,times(1)).capture("PP123",order);
  assertNull(jdbc.queryForObject("SELECT paid_at FROM restaurant_order WHERE id=?",Object.class,order));snapshot();
 }
 @Test void partialRefundIsHeldForReviewAndRetryDoesNotDuplicateLedger() throws Exception {
  create("PAYPAL");when(paypal.create(order,9833)).thenReturn(provider("CREATED","98.33","AUD"));start("PAYPAL");em.flush();
  when(paypal.details("PP123")).thenReturn(provider("COMPLETED","98.33","AUD"));
  when(paypal.captureDetails("CAP1")).thenReturn(capture("98.33","AUD","PARTIALLY_REFUNDED"));
  when(paypal.refundDetails("RFPART")).thenReturn(json.valueToTree(Map.of("id","RFPART","status","COMPLETED","amount",Map.of("currency_code","AUD","value","10.00"),"links",List.of(Map.of("rel","up","href","https://api-m.sandbox.paypal.com/v2/payments/captures/CAP1")))));
  event("WH-"+UUID.randomUUID(),"PAYMENT.CAPTURE.REFUNDED","RFPART");assertTrue(inbox.processOne());em.flush();
  assertEquals("MANUAL_REVIEW",jdbc.queryForObject("SELECT refund_status FROM restaurant_order WHERE id=?",String.class,order));
  event("WH-"+UUID.randomUUID(),"PAYMENT.CAPTURE.REFUNDED","RFPART");assertTrue(inbox.processOne());em.flush();
  assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM paypal_refund WHERE provider_refund_id='RFPART'",Integer.class));
  assertEquals(1000L,jdbc.queryForObject("SELECT amount_minor FROM paypal_refund WHERE provider_refund_id='RFPART'",Long.class));
  snapshot();
 }
 @ParameterizedTest @ValueSource(booleans = {false, true})
 void wrongProviderAmountAndCurrencyNeverMarkPaid(boolean comboOrder) throws Exception {
  create("PAYPAL", comboOrder); when(paypal.create(order,9833)).thenReturn(provider("CREATED","98.33","AUD"));start("PAYPAL");
  for(String[] bad:List.of(new String[]{"85.50","AUD"},new String[]{"102.60","AUD"},new String[]{"98.33","USD"})){
   when(paypal.details("PP123")).thenReturn(provider("APPROVED",bad[0],bad[1]));
   mvc.perform(post("/api/payments/"+order+"/check").with(csrf()).header("X-Order-Token",token)).andExpect(status().isConflict());
  }
  verify(paypal,never()).capture(anyString(),any());
  assertNull(jdbc.queryForObject("SELECT paid_at FROM restaurant_order WHERE id=?",Object.class,order)); snapshot();
 }
 @Test void payidInstructionsAndIdempotentStaffConfirmationUseFinalTotal() throws Exception {
  create("PAYID");
  jdbc.update("UPDATE restaurant_holiday_definition SET name='Changed',active=false,surcharge_percentage=20 WHERE id=?",holiday);em.clear();
  start("PAYID"); em.flush();em.clear();
  long version=jdbc.queryForObject("SELECT version FROM restaurant_order WHERE id=?",Long.class,order);
  String body="{\"version\":"+version+",\"bankReceiptChecked\":true,\"bankReference\":\"BANK1\"}";
  for(int i=0;i<2;i++)mvc.perform(post("/api/staff/payments/"+order+"/payid-confirm").with(user("front").roles("FOH")).with(csrf()).contentType("application/json").content(body))
   .andExpect(status().isOk()).andExpect(jsonPath("$.totalMinor").value(9833)).andExpect(jsonPath("$.paid").value(true));
  em.flush();snapshot();verify(paypal,never()).create(any(),anyLong());
 }
 @Test void unpaidCancellationCreatesNoRefundObligation() throws Exception {
  create("PAYPAL");em.flush();em.clear();
  long version=jdbc.queryForObject("SELECT version FROM restaurant_order WHERE id=?",Long.class,order);
  mvc.perform(patch("/api/staff/orders/"+order+"/status").with(user("owner").roles("ADMIN")).with(csrf()).contentType("application/json")
   .content(json.writeValueAsString(Map.of("version",version,"status","CANCELLED","reason","Customer request","paymentCollected",false))))
   .andExpect(status().isNoContent());
  em.flush();assertEquals("NONE",jdbc.queryForObject("SELECT refund_status FROM restaurant_order WHERE id=?",String.class,order));
  snapshot();verify(paypal,never()).create(any(),anyLong());
 }
 @ParameterizedTest @ValueSource(booleans = {false, true})
 void payAtRestaurantShowsFinalTotalAndNoProviderRequest(boolean comboOrder) throws Exception {
  create("PAY_AT_RESTAURANT", comboOrder);
  jdbc.update("UPDATE restaurant_holiday_definition SET name='Changed',active=false,surcharge_percentage=20 WHERE id=?",holiday);em.clear();
  mvc.perform(get("/api/staff/orders/"+order).with(user("front").roles("FOH"))).andExpect(status().isOk())
   .andExpect(jsonPath("$.totalMinor").value(9833)).andExpect(jsonPath("$.financialSnapshot.holidaySurchargeMinor").value(1283));
  start("PAY_AT_RESTAURANT");verify(paypal,never()).create(any(),anyLong());snapshot();
 }
}
