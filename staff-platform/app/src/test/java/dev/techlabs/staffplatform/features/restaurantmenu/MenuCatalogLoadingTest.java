package dev.techlabs.staffplatform.features.restaurantmenu;
import com.google.gson.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class MenuCatalogLoadingTest {
  @Test public void absentOptionalDescriptionAlsoLoadsWithoutFabricatingText(){
    FakeMenuRepository f=new FakeMenuRepository();f.menu.getAsJsonArray("items").get(0).getAsJsonObject().remove("description");
    assertFalse(f.catalog().menu.getAsJsonArray("items").get(0).getAsJsonObject().has("description"));
  }
  @Test public void readAcceptanceDoesNotWeakenSaveDescriptionValidation(){
    FakeMenuRepository f=new FakeMenuRepository();JsonObject item=f.menu.getAsJsonArray("items").get(0).getAsJsonObject();
    item.add("description",JsonNull.INSTANCE);assertNotNull(f.catalog());
    assertThrows(IllegalArgumentException.class,()->RestaurantMenuApi.request("item",item));
  }
  @Test public void malformedItemsIdentifyEndpointAndFieldWithoutEchoingValue(){
    FakeMenuRepository f=new FakeMenuRepository();f.menu.getAsJsonArray("items").get(0).getAsJsonObject().addProperty("categoryId","sensitive-response-value");
    MenuResponseException error=assertThrows(MenuResponseException.class,f::catalog);
    assertEquals("api/staff/menu/items",error.endpoint);assertEquals("$.items[0].categoryId",error.location);
    assertFalse(error.getMessage().contains("sensitive-response-value"));
  }
  @Test public void malformedCollectionsAndGroupsHaveIndependentLocations(){
    FakeMenuRepository f=new FakeMenuRepository();f.collections.get(0).getAsJsonObject().remove("memberships");
    MenuResponseException collection=assertThrows(MenuResponseException.class,f::catalog);
    assertEquals("api/staff/menu/collections",collection.endpoint);assertEquals("$[0].memberships",collection.location);
    f=new FakeMenuRepository();f.groups.get(0).getAsJsonObject().remove("options");
    FakeMenuRepository selected=f;MenuResponseException group=assertThrows(MenuResponseException.class,selected::catalog);
    assertEquals("api/staff/menu/option-groups",group.endpoint);assertEquals("$[0].options",group.location);
  }
  @Test public void v20NullDescriptionIsValidReadData() {
    FakeMenuRepository fixture=new FakeMenuRepository();
    // V20__extend_main_menu_numbered_items_and_drinks.sql intentionally seeds NULL descriptions.
    fixture.menu.getAsJsonArray("items").get(0).getAsJsonObject().add("description",JsonNull.INSTANCE);
    RestaurantMenuRepository.Catalog catalog=fixture.catalog();
    assertEquals(1,catalog.menu.getAsJsonArray("items").size());
    assertTrue(catalog.menu.getAsJsonArray("items").get(0).getAsJsonObject().get("description").isJsonNull());
  }
}
