Your Logcat confirms that the lifecycle experiment worked. We can now move forward with building the StaffPlatform left sidebar and top navigation bar.

## What your Logcat proves

Look at this sequence from your screenshot:

```
12:30:29.873  onPause()
12:30:29.875  onStop()
12:30:29.876  onDestroy()

12:30:29.902  onCreate()
12:30:29.905  Activity=122858196
12:30:29.921  onStart()
12:30:29.923  onResume()
```

Then another rotation:

```
12:30:34.303  onPause()
12:30:34.306  onStop()
12:30:34.307  onDestroy()

12:30:34.359  onCreate()
12:30:34.361  Activity=37547094
12:30:34.378  onStart()
12:30:34.379  onResume()
```

Notice that the Activity identity changed.

This confirms that Android destroyed the previous Activity and created a new one.

It does not, by itself, prove ViewModel retention, but your earlier debugger experiment provided evidence of that.

We now have enough understanding to begin building the shell.

# Next phase — StaffPlatform application shell

Our target architecture is:

StaffPlatform

Dashboard

Orders

Settings

Dashboard

Main content area

We'll construct this using Java and native Android XML.

The sidebar will eventually support collapsing, nested menu items and role-based navigation. The main content area will host independent Fragments.

## Step 1 — Understand the layout structure

Before writing XML, understand what we're going to build:

```
MainActivity
│
└── Root Layout
    │
    ├── Top Bar
    │   ├── Hamburger Button
    │   ├── Application Title
    │   └── Notification / User Controls
    │
    └── Horizontal Content Layout
        │
        ├── Left Sidebar
        │   ├── Dashboard
        │   ├── Orders
        │   └── Settings
        │
        └── Main Content Container
            └── Future Fragment screens
```

The important design decision is that the top bar and sidebar belong to the Activity's persistent shell, while feature screens will be placed inside the main content container.

When the user navigates from Dashboard to Orders, we will replace the content Fragment rather than replace the entire Activity.

This means the sidebar and top bar remain in place during ordinary navigation.

## Step 2 — Create the shell XML

We'll start with the layout only, without introducing navigation logic yet.

Create:

`app/src/main/res/layout/activity_staff_shell.xml`

Use this initial structure:

```
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout
    xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/staffShell"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical">

    <!-- TOP BAR -->
    <LinearLayout
        android:id="@+id/topBar"
        android:layout_width="match_parent"
        android:layout_height="56dp"
        android:orientation="horizontal"
        android:gravity="center_vertical"
        android:paddingHorizontal="16dp"
        android:background="#263238">

        <Button
            android:id="@+id/menuToggleButton"
            android:layout_width="48dp"
            android:layout_height="48dp"
            android:text="☰" />

        <TextView
            android:id="@+id/appTitle"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="StaffPlatform"
            android:textColor="#FFFFFF"
            android:textSize="20sp"
            android:layout_marginStart="16dp" />

    </LinearLayout>

    <!-- SIDEBAR + MAIN CONTENT -->
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:orientation="horizontal">

        <!-- SIDEBAR -->
        <LinearLayout
            android:id="@+id/sidebar"
            android:layout_width="220dp"
            android:layout_height="match_parent"
            android:orientation="vertical"
            android:padding="12dp"
            android:background="#ECEFF1">

            <Button
                android:id="@+id/dashboardButton"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:text="Dashboard" />

            <Button
                android:id="@+id/ordersButton"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:text="Orders" />

            <Button
                android:id="@+id/settingsButton"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:text="Settings" />

        </LinearLayout>

        <!-- MAIN CONTENT -->
        <FrameLayout
            android:id="@+id/mainContent"
            android:layout_width="0dp"
            android:layout_height="match_parent"
            android:layout_weight="1"
            android:background="#FFFFFF">

            <TextView
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_gravity="center"
                android:text="Dashboard Content"
                android:textSize="24sp" />

        </FrameLayout>

    </LinearLayout>

</LinearLayout>
```

This is a deliberately simple first version. Later we'll replace the hardcoded labels and colors with resources, introduce reusable menu definitions, and implement navigation state.

## Step 3 — Connect the layout to MainActivity

For this first visual experiment, change:

```
setContentView(R.layout.activity_main);
```

to:

```
setContentView(R.layout.activity_staff_shell);
```

Important: Your existing `MainActivity` still references `welcomeText`, `changeMessageButton`, and `R.id.main`. Those Views do not exist in the new layout.

For now, comment out the old ViewModel observer, button listener, and the old window-insets listener that targets `R.id.main`. Keep your lifecycle logging.

Then run the application.

You should see a top bar, a sidebar with three buttons, and a Dashboard content area.

The buttons won't navigate yet. That's intentional.

Our next milestone: Make the hamburger button collapse and expand the sidebar, with the collapsed state managed by a ViewModel rather than stored only in the View objects.

That will directly apply everything you've learned about LiveData, observers, and Activity recreation.
