package dev.techlabs.staffplatform.navigation;

import java.util.Arrays;
import java.util.List;


import dev.techlabs.staffplatform.R;

public class NavigationProvider {

    public static List<NavigationItem> getSidebarItems() {

        return Arrays.asList(

                new NavigationItem(
                        "dashboard",
                        "Dashboard",
                        R.drawable.ic_dashboard
                ),

                new NavigationItem(
                        "reservations",
                        "Reservations",
                        R.drawable.ic_reservations
                ),

                new NavigationItem(
                        "orders",
                        "Orders",
                        R.drawable.ic_orders
                ),

                new NavigationItem(
                        "settings",
                        "Settings",
                        R.drawable.ic_settings,
                        Arrays.asList(
                                new NavigationItem(
                                        "settings.businessSettings",
                                        "Business Settings",
                                        0
                                ),
                                new NavigationItem(
                                        "settings.paypal",
                                        "PayPal Settings",
                                        0
                                ),
                                new NavigationItem(
                                        "settings.emailSmtp",
                                        "Email / SMTP",
                                        0
                                ),
                                new NavigationItem(
                                        "settings.printer",
                                        "Printer",
                                        0
                                ),
                                new NavigationItem(
                                        "settings.restaurants",
                                        "Restaurant Settings",
                                        0
                                ),
                                new NavigationItem("settings.googleReviews", "Google Reviews", 0),
                                new NavigationItem("settings.testimonials", "Testimonials", 0),
                                new NavigationItem(
                                        "settings.restaurantMenu",
                                        "Restaurant Menu",
                                        0
                                ),
                                new NavigationItem(
                                        "settings.homePage",
                                        "Home Page",
                                        0
                                ),
                                new NavigationItem(
                                        "settings.staff",
                                        "Staff Admin",
                                        0
                                )

                        )
                ),
                new NavigationItem(
                        "admin",
                        "Admin",
                        R.drawable.ic_settings,
                        Arrays.asList(new NavigationItem("admin.timekeeping", "Timekeeping", 0))
                )
        );
    }
}