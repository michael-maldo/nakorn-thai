package dev.techlabs.staffplatform;

import android.util.Log;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class MainViewModel extends ViewModel{
    private static final String TAG = "MainViewModel";
    private final MutableLiveData<Boolean> sidebarExpanded = new MutableLiveData<>(true);
    private final MutableLiveData<String> selectedNavigation = new MutableLiveData<>("dashboard");
    private final MutableLiveData<Set<String>> expandedMenus = new MutableLiveData<>(Collections.emptySet());

    private String sessionKey;
    public boolean bindSession(String key) {
        if (java.util.Objects.equals(sessionKey, key)) return false;
        sessionKey = key;
        expandedMenus.setValue(Collections.emptySet());
        sidebarExpanded.setValue(true);
        selectedNavigation.setValue("dashboard");
        return true;
    }

    public MainViewModel() {
        // The constructor at line 21 only logs creation;
        // it does not populate navigation or create Views.
        Log.d(TAG, "Constructor executed");
    }
    public LiveData<Boolean> getSidebarExpanded() {
        return sidebarExpanded;
    }
    public void toggleSidebar() {
        Boolean current = sidebarExpanded.getValue();
        sidebarExpanded.setValue(!Boolean.TRUE.equals(current));
    }


    public LiveData<String> getSelectedNavigation() {
        return selectedNavigation;
    }
    public void selectNavigation(String navigationId) {
        selectedNavigation.setValue(navigationId);
    }

    public LiveData<Set<String>> getExpandedMenus() {
        return expandedMenus;
    }

    public void toggleMenu(String menuId) {

        Set<String> current = expandedMenus.getValue();

        Set<String> updated = new HashSet<>();

        if (current != null) {
            updated.addAll(current);
        }

        if (updated.contains(menuId)) {
            updated.remove(menuId);
        } else {
            updated.add(menuId);
        }

        expandedMenus.setValue(updated);
    }
}
