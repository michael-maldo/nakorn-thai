package dev.techlabs.staffplatform.features.dashboard;

import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import dev.techlabs.staffplatform.R;

public class DashboardFragment extends Fragment {

    private static final String TAG = "DashboardFragment";

    public DashboardFragment() {
        // Required public empty constructor
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {

        Log.d(TAG, "onCreateView()");

        return inflater.inflate(
                R.layout.fragment_dashboard,
                container,
                false
        );
    }
}
