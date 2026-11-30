Let's proceed to Fragments, our next milestone in building StaffPlatform.

Until now, we've implemented the persistent top bar, collapsible sidebar, navigation model, selection highlighting, and ViewModel state retention.

Now we'll make the main content area capable of displaying independent feature screens.

We'll start with DashboardFragment only. Once you understand how Android creates and displays it, we'll add Orders and Settings.

## 1. First, what is a Fragment?

Think of the difference this way:

- `MainActivity` owns the entire staff application window.
- `DashboardFragment` owns only the Dashboard content area.
- `FragmentManager` manages which Fragment is attached to that area.

StaffPlatform

Dashboard

Orders

Settings

FRAGMENT CONTENT AREA

Dashboard

Welcome to StaffPlatform

DashboardFragment

The shell stays in place. Only the content inside the Fragment container changes.

A Fragment is not a separate Android application window. It is a reusable UI component hosted by an Activity, with its own lifecycle.

## 2. Create DashboardFragment.java

In Android Studio, create a package:

`dev.techlabs.staffplatform.features.dashboard`

Inside it, create a Java class named `DashboardFragment`.

```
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
```

Notice this line:

```
public class DashboardFragment extends Fragment
```

Previously, we used:

```
public class MainActivity extends AppCompatActivity
```

An Activity is a top-level Android UI component. A Fragment is hosted inside an Activity.

And notice the difference between these methods:

```
setContentView(R.layout.activity_staff_shell);
```

This is called by the Activity to establish its screen layout.

```
inflater.inflate(R.layout.fragment_dashboard, container, false);
```

This creates the Fragment's View hierarchy, which the FragmentManager will attach to its container.

## 3. Create fragment_dashboard.xml

Create this file:

`app/src/main/res/layout/fragment_dashboard.xml`

```
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout
    xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:padding="24dp">

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="Dashboard"
        android:textSize="24sp"
        android:textStyle="bold"
        android:textColor="#263238" />

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_marginTop="12dp"
        android:text="Welcome to StaffPlatform"
        android:textSize="16sp"
        android:textColor="#263238" />

</LinearLayout>
```

We're using hardcoded text temporarily to keep this exercise focused on Fragments. Later we'll move it to `strings.xml`.

## 4. Prepare the main content container

Open `activity_staff_shell.xml`.

Find the View that currently displays Dashboard Content.

We need to replace that placeholder with a Fragment container.

For example, if your existing main content section looks like this:

```
<FrameLayout
    android:id="@+id/mainContent"
    android:layout_width="0dp"
    android:layout_height="match_parent"
    android:layout_weight="1">

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="Dashboard Content" />

</FrameLayout>
```

Replace that section with:

```
<androidx.fragment.app.FragmentContainerView
    android:id="@+id/mainContent"
    android:layout_width="0dp"
    android:layout_height="match_parent"
    android:layout_weight="1" />
```

Important: Keep the existing parent `LinearLayout`, sidebar, and top bar unchanged. The example assumes your main content area is in a horizontal weighted `LinearLayout`. If your actual XML uses different layout constraints, preserve those instead.

## 5. Display DashboardFragment from MainActivity

Add these imports:

```
import androidx.fragment.app.FragmentManager;
import dev.techlabs.staffplatform.features.dashboard.DashboardFragment;
```

Inside `MainActivity.onCreate()`, after `setContentView()`:

```
if (savedInstanceState == null) {

    getSupportFragmentManager()
            .beginTransaction()
            .replace(
                    R.id.mainContent,
                    new DashboardFragment()
            )
            .commit();
}
```

This is the key operation.

Let's break it down:

```
getSupportFragmentManager()
```

Obtains the Activity's FragmentManager.

```
.beginTransaction()
```

Starts a transaction describing changes to the hosted Fragments.

```
.replace(R.id.mainContent, new DashboardFragment())
```

Requests that DashboardFragment occupy the `mainContent` container, replacing any existing Fragment there.

```
.commit()
```

Schedules the transaction to execute on the main thread.

### Why check `savedInstanceState == null`?

During rotation, Android normally recreates the Activity and automatically restores its Fragments.

Without this condition, you could unnecessarily replace the restored Fragment with a new instance.

So we create the initial DashboardFragment only on a fresh Activity creation.

## 6. Run and verify

Run StaffPlatform on your Samsung tablet.

You should see your existing top bar and sidebar, but the main content should now display:

Dashboard

Welcome to StaffPlatform

Test rotation. The Dashboard should still appear, and your sidebar state and selected navigation should remain intact.

In Logcat, filter:

```
package:mine tag:DashboardFragment
```

You should see `onCreateView()` when the Fragment creates its View, including when its View is recreated after rotation.

One important limitation at this stage: clicking Orders or Settings will still change the selected navigation highlight, but won't change the displayed Fragment. We haven't connected navigation state to FragmentManager yet.

Your checkpoint: Create `DashboardFragment.java`, `fragment_dashboard.xml`, and the `FragmentContainerView`, then run the app.

Once that works, we'll connect `selectedNavigation` to the FragmentManager so clicking Orders loads `OrdersFragment`, clicking Settings loads `SettingsFragment`, and the top bar/sidebar remain persistent.
