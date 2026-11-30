package dev.techlabs.staffplatform.auth;

import dev.techlabs.staffplatform.StaffPlatformApplication;
import dev.techlabs.staffplatform.identity.data.*;

/** Exists only in the instrumentation APK; the production manifest never references it. */
public final class TestStaffApplication extends StaffPlatformApplication {
  public FakeAuthBackend backend;
  public dev.techlabs.staffplatform.features.staffadmin.FakeStaffAdminRepository staffAdmin;
  public dev.techlabs.staffplatform.features.homepage.FakeHomePageRepository homePage;
  public FakeBusinessSettingsRepository settings;
  public FakePayPalSettingsRepository paypal;
  public FakeSmtpSettingsRepository smtp;
  public FakeRestaurantSchedulingRepository scheduling;
  public FakeHolidayRepository holidays;
  @Override public dev.techlabs.staffplatform.features.restaurantscheduling.HolidayRepository holidays() { return holidays; }
  public dev.techlabs.staffplatform.features.restaurantmenu.FakeMenuRepository menu;
  @Override public dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuRepository restaurantMenu() { return menu; }
  @Override public dev.techlabs.staffplatform.features.restaurantscheduling.RestaurantSchedulingRepository restaurantScheduling() {
    return scheduling;
  }
  private SessionManager manager;
  private dev.techlabs.staffplatform.ordering.data.OrdersGraph testOrders;
  @Override public synchronized dev.techlabs.staffplatform.ordering.data.OrdersGraph ordersGraph() {
    if (testOrders == null) testOrders = new dev.techlabs.staffplatform.ordering.data.OrdersGraph(this, sessions());
    return testOrders;
  }
  @Override public void onCreate() { super.onCreate(); reset(true); }
  public synchronized void reset(boolean authenticated) {
    if (testOrders != null) { testOrders.close(); testOrders = null; }
    if (manager != null) manager.close();
    backend = new FakeAuthBackend(); backend.refreshPresent = authenticated;
    FakeAuthBackend selected = backend;
    manager = new SessionManager(() -> selected, new FakeAuthBackend.Flags());
    settings = new FakeBusinessSettingsRepository(manager);
    paypal = new FakePayPalSettingsRepository(manager);
    smtp = new FakeSmtpSettingsRepository(manager);
    scheduling = new FakeRestaurantSchedulingRepository(manager);
    holidays = new FakeHolidayRepository(manager);
    menu = new dev.techlabs.staffplatform.features.restaurantmenu.FakeMenuRepository(manager);
    homePage = new dev.techlabs.staffplatform.features.homepage.FakeHomePageRepository(manager);
    staffAdmin = new dev.techlabs.staffplatform.features.staffadmin.FakeStaffAdminRepository(manager);
    manager.start();
  }
  @Override public dev.techlabs.staffplatform.features.paypal.PayPalSettingsRepository paypalSettings() {
    return paypal;
  }
  @Override public dev.techlabs.staffplatform.features.smtpsettings.SmtpSettingsRepository smtpSettings() {
    return smtp;
  }
  @Override public dev.techlabs.staffplatform.features.homepage.HomePageRepository homePage() { return homePage; }
  @Override public dev.techlabs.staffplatform.features.staffadmin.StaffAdminRepository staffAdmin() { return staffAdmin; }
  @Override public synchronized SessionManager sessions() { return manager; }
  @Override public dev.techlabs.staffplatform.features.businesssettings.BusinessSettingsRepository businessSettings() {
    return settings;
  }
}
