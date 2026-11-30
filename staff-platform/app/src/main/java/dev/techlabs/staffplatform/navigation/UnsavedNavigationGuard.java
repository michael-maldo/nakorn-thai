package dev.techlabs.staffplatform.navigation;

/** A destination may defer a user-requested shell navigation until its draft is discarded. */
public interface UnsavedNavigationGuard {
  boolean confirmNavigation(String destination);
}
