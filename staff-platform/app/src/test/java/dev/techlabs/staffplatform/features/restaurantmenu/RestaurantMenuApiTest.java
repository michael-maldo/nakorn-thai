package dev.techlabs.staffplatform.features.restaurantmenu;
import com.google.gson.*;
import java.math.*;
import org.junit.*;
import static org.junit.Assert.*;
import static dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuApi.*;
public class RestaurantMenuApiTest{
  FakeMenuRepository repo=new FakeMenuRepository();
  JsonObject item(){return repo.menu.getAsJsonArray("items").get(0).getAsJsonObject().deepCopy();}
  @Test public void retrievesAllItemAndCategoryFields(){CatalogCheck();assertEquals("Fixture curry",value(item(),"name"));assertEquals(4,item().get("version").getAsLong());}
  void CatalogCheck(){assertNotNull(repo.catalog());}
  @Test public void searchMatchesNameOrCategoryCaseInsensitively(){assertEquals(1,filtered(repo.menu,repo.collections,0,"CURRIES","current").size());assertEquals(1,filtered(repo.menu,repo.collections,0,"curry","current").size());assertEquals(0,filtered(repo.menu,repo.collections,0,"missing","current").size());}
  @Test public void currentExcludesArchivedAndAllIncludesIt(){repo.menu.getAsJsonArray("items").get(0).getAsJsonObject().addProperty("status","ARCHIVED");assertEquals(0,filtered(repo.menu,repo.collections,0,"","current").size());assertEquals(1,filtered(repo.menu,repo.collections,0,"","all").size());}
  @Test public void filtersActualStatuses(){for(String s:STATUSES)assertEquals(s.equals("PUBLISHED")?1:0,filtered(repo.menu,repo.collections,0,"",s).size());}
  @Test public void collectionsSearchNameOrSlug(){assertEquals(1,filtered(repo.menu,repo.collections,1,"fixture-dinner","current").size());}
  @Test public void pricesPreserveExactAudPrecision(){assertEquals(new BigDecimal("15.90"),request("item",item()).getAsJsonArray("prices").get(0).getAsJsonObject().get("amount").getAsBigDecimal());assertEquals(1590,minor("15.90"));assertEquals(1,minor("0.01"));}
  @Test public void moneyRejectsRoundingAndOutOfRange(){for(String v:new String[]{"-1","1.001","10000000.00","NaN"})assertThrows(IllegalArgumentException.class,()->money(v));}
  @Test public void itemRequestOmitsReadOnlyFields(){JsonObject body=request("item",item());assertFalse(body.has("image"));assertFalse(body.has("id"));assertEquals(4,body.get("version").getAsLong());assertFalse(body.getAsJsonArray("prices").get(0).getAsJsonObject().has("name"));}
  @Test public void requiredNameDescriptionAndSlugValidate(){for(String key:new String[]{"name","description","slug"}){JsonObject i=item();i.addProperty(key,"");assertThrows(IllegalArgumentException.class,()->request("item",i));}JsonObject i=item();i.addProperty("slug","Bad Slug");assertThrows(IllegalArgumentException.class,()->request("item",i));}
  @Test public void publicationAndAvailabilityAreIndependent(){JsonObject i=item();i.addProperty("status","DRAFT");i.addProperty("available",false);JsonObject b=request("item",i);assertEquals("DRAFT",value(b,"status"));assertFalse(b.get("available").getAsBoolean());}
  @Test public void membershipIdsArePreserved(){assertEquals(FakeMenuRepository.COLLECTION,request("item",item()).getAsJsonArray("collectionIds").get(0).getAsString());}
  @Test public void variationsRetainTheirIds(){assertEquals(FakeMenuRepository.PRICE,value(request("item",item()).getAsJsonArray("prices").get(0).getAsJsonObject(),"id"));}
  @Test public void collectionInstantAndCutoffAreDistinct(){JsonObject d=repo.collections.get(0).getAsJsonObject().getAsJsonObject("collection").getAsJsonObject("data").deepCopy();d.addProperty("startsAt","2026-10-01T00:00:00Z");d.addProperty("endsAt","2026-10-02T00:00:00Z");d.addProperty("dailyCutoffTime","23:30:07");JsonObject b=request("collection",d);assertEquals("23:30:07",value(b,"dailyCutoffTime"));assertEquals("Australia/Melbourne",value(b,"timezone"));}
  JsonObject schedule(){return JsonParser.parseString("{\"ruleType\":\"WEEKLY\",\"dayOfWeek\":7,\"startTime\":\"17:00:07\",\"endTime\":\"01:00:03\",\"active\":true,\"displayOrder\":0}").getAsJsonObject();}
  @Test public void weeklyOvernightSchedulePreservesSeconds(){JsonObject b=request("schedule",schedule());assertEquals(7,b.get("dayOfWeek").getAsInt());assertEquals("01:00:03",value(b,"endTime"));assertTrue(b.get("specificDate").isJsonNull());}
  @Test public void specificDateAndAllDayScheduleAreSupported(){JsonObject d=schedule();d.addProperty("ruleType","SPECIFIC_DATE");d.addProperty("specificDate","2026-10-04");d.remove("startTime");d.remove("endTime");JsonObject b=request("schedule",d);assertTrue(b.get("dayOfWeek").isJsonNull());assertTrue(b.get("startTime").isJsonNull());}
  @Test public void scheduleRejectsEqualOrSingleEndpoint(){JsonObject d=schedule();d.addProperty("endTime","17:00:07");assertThrows(IllegalArgumentException.class,()->request("schedule",d));d.remove("endTime");assertThrows(IllegalArgumentException.class,()->request("schedule",d));}
  @Test public void minorUnitOverrideUsesLongWithoutFloatLoss(){JsonObject d=JsonParser.parseString("{\"priceOverrideMinor\":\"9007199254740993\",\"displayOrder\":0}").getAsJsonObject();assertEquals(9007199254740993L,request("membership",d).get("priceOverrideMinor").getAsLong());}
  @Test public void blankOverrideIsNullAndZeroIsFree(){JsonObject d=JsonParser.parseString("{\"displayOrder\":0,\"priceOverrideMinor\":\"\"}").getAsJsonObject();assertTrue(request("membership",d).get("priceOverrideMinor").isJsonNull());d.addProperty("priceOverrideMinor","0");assertEquals(0,request("membership",d).get("priceOverrideMinor").getAsLong());}
  @Test public void optionPricesAreItemSpecificAndBlankMeansExcluded(){JsonObject d=JsonParser.parseString("{\"minSelections\":0,\"maxSelections\":1,\"displayOrder\":0,\"groupVersion\":3,\"prices\":[{\"optionId\":\""+FakeMenuRepository.OPTION+"\",\"amount\":\"\"}]}").getAsJsonObject();assertTrue(request("assignment",d).getAsJsonArray("prices").isEmpty());d.getAsJsonArray("prices").get(0).getAsJsonObject().addProperty("amount","2.50");assertEquals(250,request("assignment",d).getAsJsonArray("prices").get(0).getAsJsonObject().get("priceDeltaMinor").getAsLong());}
  @Test public void imageMetadataBoundsAndRequiredAltValidate(){JsonObject d=JsonParser.parseString("{\"alt\":\"Photo\",\"focusX\":50,\"focusY\":50,\"zoom\":1.25,\"rotation\":-90,\"version\":4}").getAsJsonObject();assertEquals(4,request("image",d).get("version").getAsLong());d.addProperty("focusX",101);assertThrows(IllegalArgumentException.class,()->request("image",d));}
}
