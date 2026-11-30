package dev.techlabs.staffplatform;

import android.app.Application;
import dev.techlabs.staffplatform.identity.data.*;
import dev.techlabs.staffplatform.shared.security.KeystoreCredentialStore;

public class StaffPlatformApplication extends Application {
  private SessionManager sessions;
  private dev.techlabs.staffplatform.ordering.data.OrdersGraph ordersGraph;
  public synchronized dev.techlabs.staffplatform.ordering.data.OrdersGraph ordersGraph() {
    if(ordersGraph==null)ordersGraph=new dev.techlabs.staffplatform.ordering.data.OrdersGraph(this,sessions());
    return ordersGraph;
  }
  public dev.techlabs.staffplatform.features.staffadmin.StaffAdminRepository staffAdmin() {
    return new dev.techlabs.staffplatform.features.staffadmin.StaffAdminRepository.Backend(sessions());
  }
  public dev.techlabs.staffplatform.features.homepage.HomePageRepository homePage() {
    return new dev.techlabs.staffplatform.features.homepage.HomePageRepository.Backend(sessions());
  }
  public dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuRepository restaurantMenu() {
    return new dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuRepository.Backend(sessions());
  }
  public dev.techlabs.staffplatform.features.restaurantscheduling.HolidayRepository holidays() {
    return new dev.techlabs.staffplatform.features.restaurantscheduling.HolidayRepository.Backend(sessions());
  }
  public dev.techlabs.staffplatform.features.restaurantscheduling.RestaurantSchedulingRepository restaurantScheduling() {
    return new dev.techlabs.staffplatform.features.restaurantscheduling.RestaurantSchedulingRepository.Backend(sessions());
  }
  public dev.techlabs.staffplatform.features.smtpsettings.SmtpSettingsRepository smtpSettings() {
    return new dev.techlabs.staffplatform.features.smtpsettings.SmtpSettingsRepository.Backend(sessions());
  }
  public dev.techlabs.staffplatform.features.paypal.PayPalSettingsRepository paypalSettings() {
    return new dev.techlabs.staffplatform.features.paypal.PayPalSettingsRepository.Backend(sessions());
  }
  public dev.techlabs.staffplatform.features.businesssettings.BusinessSettingsRepository businessSettings() {
    return new dev.techlabs.staffplatform.features.businesssettings.BusinessSettingsRepository.Backend(sessions());
  }
  public synchronized SessionManager sessions() {
    if (sessions == null) {
      SessionFlags flags = new PrivateSessionFlags(this);
      sessions = new SessionManager(() -> new HttpAuthBackend(BuildConfig.API_BASE_URL,
          new KeystoreCredentialStore(this), flags), flags);
      sessions.start();
    }
    return sessions;
  }
}
