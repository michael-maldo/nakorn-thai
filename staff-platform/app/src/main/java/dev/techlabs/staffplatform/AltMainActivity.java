package dev.techlabs.staffplatform;

import android.os.Bundle;
import android.util.Log;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleObserver;
import androidx.lifecycle.OnLifecycleEvent;
import androidx.lifecycle.ViewModelProvider;

public class AltMainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    private MainViewModel viewModel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Log.d(TAG, "LIFECYCLE: onCreate()");
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.alt_activity_main);

        viewModel = new ViewModelProvider(this).get(MainViewModel.class);

        // Add a lifecycle observer
        getLifecycle().addObserver(new LifecycleObserver() {
            @OnLifecycleEvent(Lifecycle.Event.ON_RESUME)
            public void onResume() {
                Log.d(TAG, "LIFECYCLE Observer: ");
                // Handle onResume event
            }

            @OnLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            public void onPause() {
                Log.d(TAG, "LIFECYCLE Observer: onPause()");
                // Handle onPause event
            }
        });


    }

    @Override
    protected void onStart(){
        Log.d(TAG, "LIFECYCLE: onStart()");
        super.onStart();
    }

    @Override
    protected void  onResume(){
        Log.d(TAG, "LIFECYCLE: onResume()");
        super.onResume();
    }

    @Override
    protected void onPause(){
        super.onPause();
        Log.d(TAG, "LIFECYCLE: onPause()");

    }

    @Override
    protected void onStop(){
        super.onStop();
        Log.d(TAG, "LIFECYCLE: onStop()");

    }

    @Override
    protected void onDestroy(){
        super.onDestroy();
        Log.d(TAG, "LIFECYCLE: onDestroy()");

    }
}
