package dev.techlabs.staffplatform.features.restaurantmenu;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.*;
import android.graphics.*;
import android.net.Uri;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.techlabs.staffplatform.*;
import dev.techlabs.staffplatform.auth.TestStaffApplication;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class RestaurantMenuUiTest{
  TestStaffApplication app;int originalRotation,originalAccelerometer;boolean rotationCaptured;
  @Before public void setup(){
    Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
    assertTrue("Wake device manually",c.getSystemService(PowerManager.class).isInteractive());
    assertFalse("Unlock device manually",c.getSystemService(KeyguardManager.class).isKeyguardLocked());
    originalRotation=android.provider.Settings.System.getInt(c.getContentResolver(),"user_rotation",0);originalAccelerometer=android.provider.Settings.System.getInt(c.getContentResolver(),"accelerometer_rotation",0);rotationCaptured=true;
    app=(TestStaffApplication)c.getApplicationContext();app.reset(true);await(()->app.sessions().isAdmin());
  }
  @After public void cleanup(){if(app!=null)app.reset(true);if(rotationCaptured)shell("cmd window user-rotation "+(originalAccelerometer==0?"lock "+originalRotation:"free"));}
  void await(java.util.function.BooleanSupplier c){long end=SystemClock.uptimeMillis()+5000;while(!c.getAsBoolean()&&SystemClock.uptimeMillis()<end)SystemClock.sleep(20);assertTrue(c.getAsBoolean());}
  void open(ActivityScenario<MainActivity> scenario){
    onView(withContentDescription("Settings")).perform(click());onView(withContentDescription("Restaurant Menu")).perform(scrollTo(),click());
    onView(withId(R.id.menuCount)).check(matches(withText("1 shown · 1 total")));
  }

  @Test public void legacyMenuRouteStillOpensRestaurantMenu() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      scenario.onActivity(activity -> new ViewModelProvider(activity).get(MainViewModel.class)
          .selectNavigation("settings.menu"));
      onView(withId(R.id.menuCount)).check(matches(withText("1 shown · 1 total")));
    }
  }

  @Test public void peerTabsKeepSelectionAndProtectCombinationDraftAcrossRecreation() {
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      open(scenario);
      menuTab(R.string.menu_items).check(matches(isSelected()));
      onView(withText("Combo Meals")).check(doesNotExist());
      menuTab(R.string.menu_collections).perform(click()).check(matches(isSelected()));
      onView(withId(R.id.menuPageTitle)).check(matches(withText(R.string.mp_collections_heading)));
      menuTab(R.string.combo_meals_title).perform(click()).check(matches(isSelected()));
      onView(withId(R.id.menuBreadcrumb)).check(matches(withText("Menu / Combinations")));
      onView(withId(R.id.comboTitle)).check(matches(withText("Combinations")));
      onView(withId(R.id.comboAdd)).perform(click());
      onView(withId(R.id.comboName)).perform(scrollTo(),replaceText("Fixture draft"),closeSoftKeyboard());
      scenario.recreate();
      menuTab(R.string.combo_meals_title).check(matches(isSelected()));
      onView(withId(R.id.comboName)).check(matches(withText("Fixture draft")));
      menuTab(R.string.menu_items).perform(click());
      onView(withText("Keep editing")).inRoot(isDialog()).perform(click());
      menuTab(R.string.combo_meals_title).check(matches(isSelected()));
      menuTab(R.string.menu_collections).perform(click());
      onView(withText("Discard")).inRoot(isDialog()).perform(click());
      menuTab(R.string.menu_collections).check(matches(isSelected()));
      menuTab(R.string.menu_items).perform(click()).check(matches(isSelected()));
      onView(withId(R.id.menuCount)).check(matches(withText("1 shown · 1 total")));
    }
  }

  private androidx.test.espresso.ViewInteraction menuTab(int title) {
    return onView(allOf(withText(title),isDescendantOfA(withId(R.id.menuTabs))));
  }
  void item(){onView(allOf(withId(R.id.menuRowText),isDescendantOfA(withTagValue(is((Object)("menu.row."+FakeMenuRepository.ITEM)))))).perform(reveal(),click());}
  void field(String key,String value){onView(withTagValue(is((Object)("menu.field."+key)))).perform(scrollTo(),replaceText(value),closeSoftKeyboard());}
  void tagged(String tag){onView(withTagValue(is((Object)tag))).perform(scrollTo(),click());}
  void save(){onView(withId(R.id.menuSave)).perform(scrollTo(),click());}
  static androidx.test.espresso.ViewAction reveal(){return new androidx.test.espresso.ViewAction(){
    public org.hamcrest.Matcher<android.view.View> getConstraints(){return isAssignableFrom(android.view.View.class);}
    public String getDescription(){return "Scroll both native scroll containers to the control";}
    public void perform(androidx.test.espresso.UiController ui,android.view.View view){view.requestRectangleOnScreen(new android.graphics.Rect(0,0,view.getWidth(),view.getHeight()),true);ui.loopMainThreadUntilIdle();}
  };}
  void section(int title){onView(allOf(withText(title),isDescendantOfA(withId(R.id.menuSectionTabs)))).perform(reveal(),click());}
  void collections(){onView(allOf(withText(R.string.menu_collections),isDescendantOfA(withId(R.id.menuTabs)))).perform(click());onView(allOf(withId(R.id.menuRowText),isDescendantOfA(withTagValue(is((Object)("menu.row."+FakeMenuRepository.COLLECTION)))))).perform(reveal(),click());}
  RestaurantMenuViewModel vm(MainActivity a){return new ViewModelProvider(a.getSupportFragmentManager().findFragmentById(R.id.mainContent)).get(RestaurantMenuViewModel.class);}
  void rotate(ActivityScenario<MainActivity>s,int orientation,int expected)throws Exception{
    // API 36+ ignores Activity orientation requests on large windows. Rotate the display as a user would.
    s.onActivity(a->a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED));
    shell("cmd window user-rotation lock "+(expected==Configuration.ORIENTATION_LANDSCAPE?1:0));AtomicBoolean ready=new AtomicBoolean();
    await(()->{s.onActivity(a->ready.set(a.getResources().getConfiguration().orientation==expected));return ready.get();});
    InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(500,5000);
  }
  void shell(String command){
    try(ParcelFileDescriptor p=InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);InputStream in=new FileInputStream(p.getFileDescriptor())){byte[] buffer=new byte[1024];while(in.read(buffer)!=-1){}}
    catch(IOException e){throw new AssertionError(e);}
  }
  void settled(){try{InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(500,5000);}catch(java.util.concurrent.TimeoutException e){throw new AssertionError(e);}}
  void snapshot(ActivityScenario<MainActivity> scenario,String name){
    settled(); // Include item animations/accessibility settling before comparing fixture images.
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();Bitmap b=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);root.draw(new Canvas(b));
      android.content.ContentValues values=new android.content.ContentValues();values.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,InstrumentationRegistry.getArguments().getString("menuScreenshotPrefix","")+name+".png");values.put(android.provider.MediaStore.Images.Media.MIME_TYPE,"image/png");values.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH,"Pictures/StaffMenuParity");
      Uri uri=java.util.Objects.requireNonNull(a.getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values));
      try(OutputStream out=java.util.Objects.requireNonNull(a.getContentResolver().openOutputStream(uri))){b.compress(Bitmap.CompressFormat.PNG,100,out);}catch(IOException e){throw new AssertionError(e);}finally{b.recycle();}});
  }
  @Test public void captureNativeFixtureScreens()throws Exception{
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);
      for(boolean landscape:new boolean[]{false,true}){
        rotate(s,landscape?ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,landscape?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT);
        String suffix=landscape?"landscape":"portrait";snapshot(s,"menu-items-"+suffix);
        item();snapshot(s,"menu-overview-"+suffix);
        section(R.string.mp_pricing);onView(withTagValue(is((Object)"menu.field.prices/0/amount"))).perform(reveal());snapshot(s,"menu-pricing-"+suffix);
        section(R.string.mp_options);snapshot(s,"menu-options-"+suffix);
        tagged("menu.assign."+FakeMenuRepository.GROUP);onView(withTagValue(is((Object)"menu.field.prices/0/amount"))).perform(reveal());snapshot(s,"menu-option-prices-"+suffix);
        onView(withId(R.id.menuCancel)).perform(reveal(),click());
        section(R.string.mp_images);onView(withTagValue(is((Object)"menu.field.focusX"))).perform(reveal());snapshot(s,"menu-images-"+suffix);
        onView(withId(R.id.menuBack)).perform(reveal(),click());
        onView(allOf(withText(R.string.menu_collections),isDescendantOfA(withId(R.id.menuTabs)))).perform(click());snapshot(s,"menu-collections-"+suffix);
        onView(allOf(withId(R.id.menuRowText),isDescendantOfA(withTagValue(is((Object)("menu.row."+FakeMenuRepository.COLLECTION)))))).perform(reveal(),click());snapshot(s,"menu-collection-overview-"+suffix);
        section(R.string.menu_items);snapshot(s,"menu-membership-"+suffix);
        section(R.string.mp_categories);snapshot(s,"menu-categories-"+suffix);
        section(R.string.mp_availability);onView(withTagValue(is((Object)"menu.field.startsAt"))).perform(reveal());snapshot(s,"menu-availability-"+suffix);
        onView(withId(R.id.menuBack)).perform(reveal(),click());onView(allOf(withText(R.string.menu_items),isDescendantOfA(withId(R.id.menuTabs)))).perform(click());
      }
      assertEquals(0,app.menu.writes);assertEquals(0,app.menu.uploads);
    }
  }
  static androidx.test.espresso.ViewAction pickDate(int year,int month,int day){
    return new androidx.test.espresso.ViewAction(){
      public org.hamcrest.Matcher<android.view.View> getConstraints(){return isAssignableFrom(android.widget.DatePicker.class);}
      public String getDescription(){return "Choose restaurant-local date in native picker";}
      public void perform(androidx.test.espresso.UiController ui,android.view.View view){((android.widget.DatePicker)view).updateDate(year,month-1,day);ui.loopMainThreadUntilIdle();}
    };
  }
  static androidx.test.espresso.ViewAction pickTime(int hour,int minute){
    return new androidx.test.espresso.ViewAction(){
      public org.hamcrest.Matcher<android.view.View> getConstraints(){return isAssignableFrom(android.widget.TimePicker.class);}
      public String getDescription(){return "Choose restaurant-local hours and minutes in native picker";}
      public void perform(androidx.test.espresso.UiController ui,android.view.View view){android.widget.TimePicker picker=(android.widget.TimePicker)view;picker.setHour(hour);picker.setMinute(minute);ui.loopMainThreadUntilIdle();}
    };
  }
  void date(String field,int year,int month,int day){
    tagged("menu.date."+field);
    onView(isAssignableFrom(android.widget.DatePicker.class)).inRoot(isDialog()).perform(pickDate(year,month,day));
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
  }
  void time(String field,int hour,int minute){
    tagged("menu.time."+field);
    onView(isAssignableFrom(android.widget.TimePicker.class)).inRoot(isDialog()).perform(pickTime(hour,minute));
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
  }
  com.google.gson.JsonObject collectionData(){
    return app.menu.collections.get(0).getAsJsonObject().getAsJsonObject("collection").getAsJsonObject("data");
  }
  @Test public void collectionAvailabilityEmptyOptionalDatesAndLayouts()throws Exception{
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);collections();section(R.string.mp_availability);
      for(boolean landscape:new boolean[]{false,true}){
        rotate(s,landscape?ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,landscape?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT);
        onView(withText(R.string.mp_broad_window)).perform(scrollTo()).check(matches(isDisplayed()));
        onView(withTagValue(is((Object)"menu.field.startsAt"))).check(matches(not(isChecked())));
        onView(withTagValue(is((Object)"menu.field.endsAt"))).check(matches(not(isChecked())));
        onView(withTagValue(is((Object)"menu.date.startsAt"))).check(matches(not(isDisplayed())));
        onView(withTagValue(is((Object)"menu.availability.period"))).perform(scrollTo()).check(matches(withText(R.string.mp_date_unrestricted)));
        tagged("menu.field.endsAt");date("endsAt",2027,7,2);time("endsAt",9,30);
        s.onActivity(a->assertEquals("2027-07-01T23:30:00Z",RestaurantMenuApi.value(vm(a).current().draft,"endsAt")));
        onView(withTagValue(is((Object)"menu.availability.period"))).perform(scrollTo());
        snapshot(s,"collection-dates-end-only-"+(landscape?"landscape":"portrait"));
        onView(withId(R.id.menuCancel)).perform(scrollTo(),click());s.onActivity(a->assertFalse(vm(a).current().dirty));
      }
      assertEquals(0,app.menu.writes);assertEquals(0,app.menu.uploads);
    }
  }
  @Test public void collectionAvailabilityPickersRetainPrecisionAcrossRotationAndFakeSave()throws Exception{
    collectionData().addProperty("startsAt","2027-01-01T12:30:07.123456789Z");
    collectionData().addProperty("timezone","UTC"); // Schedule timezone must not interpret these controls.
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);collections();section(R.string.mp_availability);
      tagged("menu.field.startsAt");onView(withTagValue(is((Object)"menu.date.startsAt"))).check(matches(not(isDisplayed())));
      tagged("menu.field.startsAt");s.onActivity(a->assertFalse(vm(a).current().dirty));
      tagged("menu.date.startsAt");
      s.recreate();
      onView(isAssignableFrom(android.widget.DatePicker.class)).inRoot(isDialog()).perform(pickDate(2027,1,4));
      onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
      time("startsAt",10,5);
      rotate(s,ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,Configuration.ORIENTATION_LANDSCAPE);
      s.recreate();s.onActivity(a->{
        assertEquals("availability",vm(a).current().section);assertTrue(vm(a).current().dirty);
        assertEquals("2027-01-03T23:05:07.123456789Z",RestaurantMenuApi.value(vm(a).current().draft,"startsAt"));
      });
      onView(withTagValue(is((Object)"menu.availability.period"))).perform(scrollTo()).check(matches(withText(containsString("10:05:07.123456789"))));
      save();assertEquals(1,app.menu.writes);
      assertEquals("2027-01-03T23:05:07.123456789Z",RestaurantMenuApi.value(app.menu.body,"startsAt"));
      assertEquals("UTC",RestaurantMenuApi.value(app.menu.body,"timezone"));assertEquals(2,app.menu.body.get("version").getAsInt());
      tagged("menu.time.startsAt");s.recreate();
      onView(isAssignableFrom(android.widget.TimePicker.class)).inRoot(isDialog()).perform(pickTime(12,40));
      onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
      onView(withId(R.id.menuCancel)).perform(scrollTo(),click());
      s.onActivity(a->{assertFalse(vm(a).current().dirty);assertEquals("2027-01-03T23:05:07.123456789Z",RestaurantMenuApi.value(vm(a).current().draft,"startsAt"));});
      assertEquals(1,app.menu.writes);
    }
  }
  @Test public void collectionAvailabilityDstErrorsAndExplicitOverlapChoice(){
    collectionData().addProperty("startsAt","2026-04-03T15:30:00Z");
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);collections();section(R.string.mp_availability);
      date("startsAt",2026,4,5);
      onView(withTagValue(is((Object)"menu.dateError.startsAt"))).perform(scrollTo()).check(matches(withText(containsString("occurs twice"))));
      tagged("+11:00");
      s.onActivity(a->assertEquals("2026-04-04T15:30:00Z",RestaurantMenuApi.value(vm(a).current().draft,"startsAt")));
      tagged("+10:00");
      s.onActivity(a->assertEquals("2026-04-04T16:30:00Z",RestaurantMenuApi.value(vm(a).current().draft,"startsAt")));
      date("startsAt",2026,10,4);time("startsAt",2,30);
      onView(withTagValue(is((Object)"menu.dateError.startsAt"))).perform(scrollTo()).check(matches(withText(containsString("does not exist"))));
      save();assertEquals(0,app.menu.writes);s.onActivity(a->assertTrue(vm(a).current().errors.containsKey("startsAt")));
      onView(withId(R.id.menuCancel)).perform(scrollTo(),click());
      s.onActivity(a->{assertFalse(vm(a).current().dirty);assertEquals("2026-04-03T15:30:00Z",RestaurantMenuApi.value(vm(a).current().draft,"startsAt"));});
    }
  }
  @Test public void sectionGuardKeepsDraftAndCancelRestoresSection(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);item();field("name","Draft section");section(R.string.mp_pricing);
      onView(withText(R.string.menu_stay)).inRoot(isDialog()).perform(click());
      s.onActivity(a->{assertEquals("overview",vm(a).current().section);assertEquals("Draft section",RestaurantMenuApi.value(vm(a).current().draft,"name"));});
      section(R.string.mp_pricing);onView(withText(R.string.menu_discard)).inRoot(isDialog()).perform(click());
      onView(withTagValue(is((Object)"menu.field.prices/0/amount"))).perform(reveal()).check(matches(withText("15.90")));
      onView(withTagValue(is((Object)"menu.field.name"))).check(doesNotExist());
      s.recreate();s.onActivity(a->assertEquals("pricing",vm(a).current().section));assertEquals(0,app.menu.writes);
    }
  }
  @Test public void nullDescriptionCatalogEnablesCreateWithoutAnyWrite(){
    app.menu.menu.getAsJsonArray("items").get(0).getAsJsonObject().add("description",com.google.gson.JsonNull.INSTANCE);
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(withId(R.id.menuCreate)).check(matches(isEnabled())).perform(click());
      onView(withTagValue(is((Object)"menu.field.description"))).perform(scrollTo()).check(matches(withText("")));
      assertEquals(0,app.menu.writes);assertEquals(0,app.menu.uploads);
    }
  }
  @Test public void unavailableOptionalOptionsDoNotDisableCreateOrExposeOptionActions(){
    app.menu=new FakeMenuRepository(app.sessions()){
      @Override public java.util.concurrent.CompletableFuture<RestaurantMenuRepository.Catalog> load(String key){
        return java.util.concurrent.CompletableFuture.completedFuture(new RestaurantMenuRepository.Catalog(
            menu,collections,null,"Options & extras unavailable: GET /api/staff/menu/option-groups returned HTTP 503. Refresh before editing options."));
      }
    };
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(withId(R.id.menuCreate)).check(matches(isEnabled()));
      onView(withId(R.id.menuMessage)).check(matches(withText(containsString("option-groups"))));
      item();onView(withTagValue(is((Object)"menu.newGroup"))).check(doesNotExist());
      assertEquals(0,app.menu.writes);
    }
  }
  @Test public void missingCategoryDisablesCreateEvenWithValidAdminAndItemData(){
    app.menu.menu.add("categories",new com.google.gson.JsonArray());
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(withId(R.id.menuCreate)).check(matches(not(isEnabled())));assertEquals(0,app.menu.writes);
    }
  }
  @Test public void failedRequiredCatalogDisablesCreateAndAllowsRefresh(){
    app.menu.failLoad=true;
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      onView(withContentDescription("Settings")).perform(click());onView(withContentDescription("Restaurant Menu")).perform(scrollTo(),click());
      onView(withId(R.id.menuCreate)).check(matches(not(isEnabled())));
      onView(withId(R.id.menuRefresh)).check(matches(isEnabled()));assertEquals(0,app.menu.writes);
    }
  }
  @Test public void nativeListShowsCategoryPricePublicationAndMembership(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(withTagValue(is((Object)("menu.row."+FakeMenuRepository.ITEM)))).check(matches(allOf(hasDescendant(withText(containsString("Fixture curry"))),hasDescendant(withText("Curries")),hasDescendant(withText(containsString("15.90"))),hasDescendant(withText("PUBLISHED")),hasDescendant(withText("Fixture dinner")))));
    }
  }
  @Test public void searchAndStatusFilteringUpdateCount(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(withId(R.id.menuSearch)).perform(replaceText("missing"),closeSoftKeyboard());
      SystemClock.sleep(300);onView(withId(R.id.menuCount)).check(matches(withText("0 shown · 1 total")));
      onView(withId(R.id.menuSearch)).perform(replaceText("curries"),closeSoftKeyboard());SystemClock.sleep(300);
      onView(withId(R.id.menuCount)).check(matches(withText("1 shown · 1 total")));
    }
  }
  @Test public void editingSaveAndCancelUseOnlyFakePersistence(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);item();field("name","Draft");onView(withId(R.id.menuCancel)).perform(scrollTo(),click());
      onView(withTagValue(is((Object)"menu.field.name"))).perform(scrollTo()).check(matches(withText("Fixture curry")));assertEquals(0,app.menu.writes);
      field("name","Changed");save();section(R.string.mp_pricing);field("prices/0/amount","17.95");save();assertEquals(2,app.menu.writes);
      assertEquals("PUT",app.menu.method);assertEquals("17.95",app.menu.body.getAsJsonArray("prices").get(0).getAsJsonObject().get("amount").getAsString());
    }
  }
  @Test public void createItemUsesNativeFormAndReturnsToSavedDetails(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(withId(R.id.menuCreate)).perform(click());field("name","Created fixture");field("slug","created-fixture");field("description","Fixture description");save();
      assertEquals("POST",app.menu.method);assertEquals("/items",app.menu.path);s.onActivity(a->assertNotNull(vm(a).current().itemId));
    }
  }
  @Test public void invalidPricePreservesInputAndProducesNoWrite(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);item();section(R.string.mp_pricing);field("prices/0/amount","1.001");save();assertEquals(0,app.menu.writes);
      onView(withTagValue(is((Object)"menu.field.prices/0/amount"))).perform(reveal()).check(matches(withText("1.001")));
      onView(withId(R.id.menuMessage)).check(matches(withText(containsString("two decimal"))));
      onView(withTagValue(is((Object)"menu.input.prices/0/amount"))).check((view,error)->{if(error!=null)throw error;assertNotNull(((com.google.android.material.textfield.TextInputLayout)view).getError());});
    }
  }
  @Test public void failedSaveRetainsDraftAndDoesNotRetry(){
    app.menu.failWrite=true;
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);item();field("name","Unsaved draft");save();assertEquals(1,app.menu.writes);
      onView(withId(R.id.menuSave)).check(matches(not(isEnabled())));
      onView(withTagValue(is((Object)"menu.field.name"))).perform(scrollTo()).check(matches(withText("Unsaved draft")));
    }
  }
  @Test public void collectionsAndChildScheduleUseExistingNativeWorkflow(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);collections();field("displayOrder","4");save();assertEquals("/collections/"+FakeMenuRepository.COLLECTION,app.menu.path);
      section(R.string.mp_availability);tagged("menu.addSchedule");field("startTime","17:00:07");field("endTime","01:00:03");save();assertTrue(app.menu.path.endsWith("/schedules"));
    }
  }
  @Test public void createCollectionAndMembershipPlacementUseNativeFields(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);onView(allOf(withText(R.string.menu_collections),isDescendantOfA(withId(R.id.menuTabs)))).perform(click());onView(withId(R.id.menuCreate)).perform(click());
      field("name","Created collection");field("slug","created-collection");save();assertEquals("POST",app.menu.method);assertEquals("/collections",app.menu.path);
      onView(withId(R.id.menuBack)).perform(scrollTo(),click());
      onView(allOf(withId(R.id.menuRowText),isDescendantOfA(withTagValue(is((Object)("menu.row."+FakeMenuRepository.COLLECTION)))))).perform(reveal(),click());
      section(R.string.mp_categories);tagged("menu.addPlacement");save();assertTrue(app.menu.path.endsWith("/categories"));
      section(R.string.menu_items);tagged("menu.addMembership");field("priceOverrideMinor","1590");save();assertTrue(app.menu.path.endsWith("/items/"+FakeMenuRepository.ITEM));
      assertEquals(1590,app.menu.body.get("priceOverrideMinor").getAsLong());
    }
  }
  @Test public void membershipOverrideAndOptionPricesRemainSeparate(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);item();section(R.string.mp_options);tagged("menu.assign."+FakeMenuRepository.GROUP);field("prices/0/amount","0.10");save();
      assertEquals(10,app.menu.body.getAsJsonArray("prices").get(0).getAsJsonObject().get("priceDeltaMinor").getAsLong());
      assertEquals(3,app.menu.body.get("groupVersion").getAsLong());
    }
  }
  @Test public void archiveRequiresExplicitConfirmation(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);item();tagged("menu.archive");assertEquals(0,app.menu.writes);
      onView(withText(R.string.mp_confirm_remove)).inRoot(isDialog()).perform(click());assertEquals("DELETE",app.menu.method);assertTrue(app.menu.path.endsWith("?version=4"));
    }
  }
  @Test public void draftAndPendingDiscardDialogSurviveRecreation(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);item();field("name","Retained");s.recreate();onView(withTagValue(is((Object)"menu.field.name"))).perform(scrollTo()).check(matches(withText("Retained")));
      onView(withContentDescription("Dashboard")).perform(click());s.recreate();settled();
      onView(withText(R.string.menu_discard)).inRoot(isDialog()).perform(click());
      s.onActivity(a->assertEquals("dashboard",new ViewModelProvider(a).get(MainViewModel.class).getSelectedNavigation().getValue()));assertEquals(0,app.menu.writes);
    }
  }
  @Test public void landscapePortraitKeepDraftAndActionsAccessible()throws Exception{
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);item();field("name","Rotated");rotate(s,ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,Configuration.ORIENTATION_LANDSCAPE);
      s.onActivity(a->{android.view.View field=a.findViewById(R.id.menuRoot).findViewWithTag("menu.field.name");assertTrue("Field must fit the form after rotation",field.getWidth()>0&&field.getWidth()<=a.findViewById(R.id.menuFields).getWidth());});
      onView(withTagValue(is((Object)"menu.field.name"))).perform(scrollTo()).check(matches(withText("Rotated")));
      rotate(s,ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,Configuration.ORIENTATION_PORTRAIT);save();assertEquals(1,app.menu.writes);
    }
  }
  @Test public void collapsedFlyoutOpensMenuWithoutExpandingSidebar(){
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      onView(withId(R.id.menuToggleButton)).perform(click());onView(withContentDescription("Settings")).perform(click());onView(withText("Restaurant Menu")).perform(scrollTo(),click());
      onView(withId(R.id.menuCount)).check(matches(withText("1 shown · 1 total")));
      s.onActivity(a->assertEquals(Boolean.FALSE,new ViewModelProvider(a).get(MainViewModel.class).getSidebarExpanded().getValue()));
    }
  }
  @Test public void unauthenticatedCannotLoadMenuAndLogoutClearsEditor(){
    app.reset(false);await(()->!app.sessions().state().busy);
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      onView(withId(R.id.loginUsername)).check(matches(isDisplayed()));assertEquals(0,app.menu.reads);
    }
    app.reset(true);await(()->app.sessions().isAdmin());
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);item();s.onActivity(a->app.sessions().logout());await(()->!app.sessions().isAdmin());
      onView(withId(R.id.menuFields)).check(doesNotExist());onView(withId(R.id.loginUsername)).check(matches(isDisplayed()));
    }
  }
  private void assertSliderColors(android.content.res.ColorStateList expected,android.content.res.ColorStateList actual){
    assertEquals(expected.getDefaultColor(),actual.getDefaultColor());assertEquals(expected.isStateful(),actual.isStateful());
    for(int[] state:new int[][]{{android.R.attr.state_enabled},{},{android.R.attr.state_enabled,android.R.attr.state_pressed},{android.R.attr.state_enabled,android.R.attr.state_focused}})
      assertEquals(expected.getColorForState(state,expected.getDefaultColor()),actual.getColorForState(state,actual.getDefaultColor()));
  }
  private com.google.android.material.slider.Slider imageSlider(MainActivity a,String key){
    return a.findViewById(R.id.menuFields).findViewWithTag("menu.field."+key);
  }
  private MenuPhotoView imagePreview(android.view.View view){
    if(view instanceof MenuPhotoView)return (MenuPhotoView)view;
    if(view instanceof android.view.ViewGroup)for(int i=0;i<((android.view.ViewGroup)view).getChildCount();i++){
      MenuPhotoView result=imagePreview(((android.view.ViewGroup)view).getChildAt(i));if(result!=null)return result;
    }
    return null;
  }
  private int previewFingerprint(MainActivity a){
    MenuPhotoView view=java.util.Objects.requireNonNull(imagePreview(a.findViewById(R.id.menuFields)));
    Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);
    view.draw(new Canvas(bitmap));int[] pixels=new int[bitmap.getWidth()*bitmap.getHeight()];
    bitmap.getPixels(pixels,0,bitmap.getWidth(),0,0,bitmap.getWidth(),bitmap.getHeight());bitmap.recycle();
    return java.util.Arrays.hashCode(pixels);
  }
  private void captureSliderComparison(ActivityScenario<MainActivity> scenario,String orientation){
    scenario.onActivity(a->{
      com.google.android.material.slider.Slider reference=imageSlider(a,"zoom");int gap=Math.round(28*a.getResources().getDisplayMetrics().density);
      Bitmap bitmap=Bitmap.createBitmap(reference.getWidth(),4*(reference.getHeight()+gap),Bitmap.Config.ARGB_8888);
      Canvas canvas=new Canvas(bitmap);canvas.drawColor(Color.WHITE);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor(Color.DKGRAY);paint.setTextSize(gap*.6f);
      int top=0;
      for(String key:new String[]{"focusX","focusY","zoom","rotation"}){
        com.google.android.material.slider.Slider slider=imageSlider(a,key);canvas.drawText(slider.getContentDescription()+": "+slider.getValue(),0,top+gap*.75f,paint);
        canvas.save();canvas.translate(0,top+gap);slider.draw(canvas);canvas.restore();top+=reference.getHeight()+gap;
      }
      android.content.ContentValues values=new android.content.ContentValues();values.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,"solid-slider-comparison-"+orientation+".png");
      values.put(android.provider.MediaStore.Images.Media.MIME_TYPE,"image/png");values.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH,"Pictures/StaffMenuParity");
      Uri uri=java.util.Objects.requireNonNull(a.getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values));
      try(OutputStream out=java.util.Objects.requireNonNull(a.getContentResolver().openOutputStream(uri))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}
      catch(IOException e){throw new AssertionError(e);}finally{bitmap.recycle();}
    });
  }
  private void assertImageValues(ActivityScenario<MainActivity> scenario,float x,float y,float zoom,float rotation){
    scenario.onActivity(a->{
      String[] keys={"focusX","focusY","zoom","rotation"};float[] expected={x,y,zoom,rotation};
      for(int i=0;i<keys.length;i++){
        assertEquals(keys[i],expected[i],imageSlider(a,keys[i]).getValue(),.001f);
        assertEquals(keys[i],expected[i],Float.parseFloat(RestaurantMenuApi.value(vm(a).current().draft,keys[i])),.001f);
      }
    });
  }
  @Test public void imageSlidersShareSolidStyleAndPreserveControlsInBothOrientations()throws Exception{
    Bitmap image=Bitmap.createBitmap(300,140,Bitmap.Config.ARGB_8888);
    for(int y=0;y<140;y++)for(int x=0;x<300;x++)image.setPixel(x,y,Color.rgb(x%256,y*2%256,(x+y)%256));
    ByteArrayOutputStream bytes=new ByteArrayOutputStream();image.compress(Bitmap.CompressFormat.PNG,100,bytes);image.recycle();byte[] png=bytes.toByteArray();
    app.menu=new FakeMenuRepository(app.sessions()){
      @Override public java.util.concurrent.CompletableFuture<byte[]> image(String key,String path){return java.util.concurrent.CompletableFuture.completedFuture(png);}
      @Override public java.util.concurrent.CompletableFuture<Void> upload(String key,String item,java.util.Map<String,String> fields,byte[] data,String mime){
        return super.upload(key,item,fields,data,mime).thenRun(()->{
          com.google.gson.JsonObject stored=menu.getAsJsonArray("items").get(0).getAsJsonObject().getAsJsonObject("image");
          for(String field:new String[]{"focusX","focusY","zoom","rotation","alt"})stored.addProperty(field,fields.get(field));
        });
      }
    };
    com.google.gson.JsonObject stored=new com.google.gson.JsonObject();
    stored.addProperty("url","/media/fixture.png");stored.addProperty("alt","Fixture image");
    stored.addProperty("focusX",37);stored.addProperty("focusY",62);stored.addProperty("zoom",1.25);stored.addProperty("rotation",-45);
    app.menu.menu.getAsJsonArray("items").get(0).getAsJsonObject().add("image",stored);
    try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
      open(s);item();section(R.string.mp_images);assertImageValues(s,37,62,1.25f,-45);settled();
      for(boolean landscape:new boolean[]{false,true}){
        rotate(s,landscape?ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,landscape?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT);
        s.onActivity(a->{
          com.google.android.material.slider.Slider reference=imageSlider(a,"zoom");
          String[] keys={"focusX","focusY","zoom","rotation"};float[] min={0,0,1,-180},max={100,100,3,180},step={1,1,0,1};
          for(int i=0;i<keys.length;i++){
            com.google.android.material.slider.Slider slider=imageSlider(a,keys[i]);
            assertFalse(keys[i]+" must not draw tick marks",slider.isTickVisible());
            assertEquals(min[i],slider.getValueFrom(),0);assertEquals(max[i],slider.getValueTo(),0);assertEquals(step[i],slider.getStepSize(),0);
            assertEquals(reference.getTrackHeight(),slider.getTrackHeight());assertEquals(reference.getThumbRadius(),slider.getThumbRadius());
            assertSliderColors(reference.getTrackActiveTintList(),slider.getTrackActiveTintList());assertSliderColors(reference.getTrackInactiveTintList(),slider.getTrackInactiveTintList());
            assertSliderColors(reference.getThumbTintList(),slider.getThumbTintList());assertEquals(reference.getPaddingTop(),slider.getPaddingTop());assertEquals(reference.getPaddingBottom(),slider.getPaddingBottom());
          }
        });
        captureSliderComparison(s,landscape?"landscape":"portrait");
        for(String key:new String[]{"focusX","focusY","zoom","rotation"}){
          int[] before={0};s.onActivity(a->before[0]=previewFingerprint(a));
          onView(withTagValue(is((Object)("menu.field."+key)))).perform(reveal(),swipeRight());
          s.onActivity(a->{
            assertEquals(imageSlider(a,key).getValue(),Float.parseFloat(RestaurantMenuApi.value(vm(a).current().draft,key)),.011f);
            assertNotEquals("Changing "+key+" must update the image preview",before[0],previewFingerprint(a));
          });
        }
        tagged("menu.resetPhoto");assertImageValues(s,50,50,1,0);
        tagged("menu.photo."+R.string.mp_move_left);assertImageValues(s,55,50,1,0);
        tagged("menu.photo."+R.string.mp_move_right);assertImageValues(s,50,50,1,0);
        tagged("menu.photo."+R.string.mp_move_up);assertImageValues(s,50,55,1,0);
        tagged("menu.photo."+R.string.mp_move_down);assertImageValues(s,50,50,1,0);
        tagged("menu.photo."+R.string.mp_zoom_in);assertImageValues(s,50,50,1.05f,0);
        tagged("menu.photo."+R.string.mp_zoom_out);assertImageValues(s,50,50,1,0);
        tagged("menu.photo."+R.string.mp_rotate_right);assertImageValues(s,50,50,1,90);
        tagged("menu.photo."+R.string.mp_rotate_left);assertImageValues(s,50,50,1,0);
        tagged("menu.photo."+R.string.mp_zoom_in);
        snapshot(s,"solid-image-sliders-"+(landscape?"landscape":"portrait"));
      }
      s.recreate();assertImageValues(s,50,50,1.05f,0);
      save();await(()->app.menu.uploads==1);assertImageValues(s,50,50,1.05f,0);
      assertEquals(1,app.menu.uploads);assertEquals(0,app.menu.writes);
    }
  }
  @Test public void imageSelectionValidationAndUploadFailureUseFakeOnly()throws Exception{
    Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
    File file=new File(c.getCacheDir(),"menu-fixture.png");Bitmap bitmap=Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888);
    try(FileOutputStream stream=new FileOutputStream(file)){bitmap.compress(Bitmap.CompressFormat.PNG,100,stream);}bitmap.recycle();
    try{
      MenuImageFiles.Upload selected=MenuImageFiles.read(c.getContentResolver(),Uri.fromFile(file));assertEquals("image/png",selected.mime);
      try(ActivityScenario<MainActivity>s=ActivityScenario.launch(MainActivity.class)){
        open(s);item();section(R.string.mp_images);s.onActivity(a->vm(a).imageSelected(Uri.fromFile(file).toString()));app.menu.failWrite=true;save();
        await(()->app.menu.uploads==1);onView(withId(R.id.menuMessage)).check(matches(withText(containsString("may have completed"))));
      }
    }finally{assertTrue(file.delete());}
  }
}
