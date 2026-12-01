package dev.techlabs.staffplatform.features.printer;

import dev.techlabs.staffplatform.printing.formatting.TypographyComparisonDocketFormatter.ColumnMode;

import dev.techlabs.staffplatform.printing.ui.PrinterManagementViewModel;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import androidx.activity.result.*;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import dev.techlabs.staffplatform.R;
import dev.techlabs.staffplatform.databinding.FragmentPrintersBinding;
import dev.techlabs.staffplatform.printing.discovery.*;
import dev.techlabs.staffplatform.printing.driver.*;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class PrinterFragment extends Fragment {
  private final java.util.List<PrinterDriver> drivers = new PrinterDriverRegistry().all();
  private FragmentPrintersBinding b;
  private PrinterManagementViewModel vm;
  private PrinterDiscovery discovery;
  private final Set<String> seen = new HashSet<>();
  private boolean filling;
  private final ActivityResultLauncher<String[]> permissions =
      registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
        if (b == null) return;
        boolean granted = !result.isEmpty() && result.values().stream().allMatch(Boolean.TRUE::equals);
        vm.message.setValue(granted
            ? "Permission granted. Choose Discover, Test Connection or Print Test Docket again."
            : "Permission denied. No printer data sent. Profiles remain available.");
        if (!granted && result.entrySet().stream().anyMatch(e ->
            !Boolean.TRUE.equals(e.getValue()) && !shouldShowRequestPermissionRationale(e.getKey()))) {
          new MaterialAlertDialogBuilder(requireContext())
              .setTitle("Printer permission")
              .setMessage("Permission can be enabled in Android app settings. Return here and choose the operation again.")
              .setNegativeButton("Cancel", null)
              .setPositiveButton("App settings", (dialog, which) -> {
                try {
                  startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                      android.net.Uri.parse("package:" + requireContext().getPackageName())));
                } catch (RuntimeException e) {
                  vm.message.setValue("App settings unavailable");
                }
              }).show();
        }
      });

  private boolean ensurePermissions(String[] required) {
    String[] missing = java.util.Arrays.stream(required).filter(permission ->
        androidx.core.content.ContextCompat.checkSelfPermission(requireContext(), permission)
            != android.content.pm.PackageManager.PERMISSION_GRANTED).toArray(String[]::new);
    if (missing.length == 0) return true;
    Runnable request = () -> permissions.launch(missing);
    if (java.util.Arrays.stream(missing).anyMatch(this::shouldShowRequestPermissionRationale)) {
      new MaterialAlertDialogBuilder(requireContext())
          .setTitle("Printer permission")
          .setMessage("Nearby devices access is needed to discover or connect to your printer. On Android 11 and earlier Bluetooth discovery needs location permission; no location is collected.")
          .setNegativeButton("Cancel", null)
          .setPositiveButton("Continue", (dialog, which) -> request.run()).show();
    } else request.run();
    return false;
  }

  private String[] lanPermissions() {
    return android.os.Build.VERSION.SDK_INT >= 37
        ? new String[]{android.Manifest.permission.ACCESS_LOCAL_NETWORK} : new String[0];
  }

  @Override
  public View onCreateView(LayoutInflater i, ViewGroup c, Bundle state) {
    b = FragmentPrintersBinding.inflate(i, c, false);
    return b.getRoot();
  }

  @Override
  public void onViewCreated(View v, Bundle state) {
    vm = new ViewModelProvider(requireActivity()).get(PrinterManagementViewModel.class);
    spinner(
        b.printerTransport,
        new String[] {
          "Network / LAN", "Bluetooth Classic (SPP)", "Bluetooth Low Energy (discovery only)"
        });
    spinner(b.printerDriver, drivers.stream().map(PrinterDriver::label).toArray(String[]::new));
    spinner(b.printerPaper, new String[] {"58 mm — 32 columns", "80 mm — 48 columns"});
    spinner(b.printerAssignment, new String[] {"Kitchen", "FOH"});
    spinner(b.printerDocketFormat, getResources().getStringArray(R.array.printer_docket_formats));
    b.printerTransport.setOnItemSelectedListener(
        selected(
            () -> {
              if (!filling) {
                stopDiscovery();
                if (vm.draft != null && !new String[] {"LAN", "CLASSIC", "BLE"}[b.printerTransport.getSelectedItemPosition()].equals(vm.draft.type))
                  b.printerEnhancedTypography.setChecked(false);
                capture();
              }
              capabilities();
            }));
    b.printerDriver.setOnItemSelectedListener(
        selected(
            () -> {
              if (!filling
                  && vm.draft != null
                  && !vm.draft.driver.equals(
                      drivers.get(b.printerDriver.getSelectedItemPosition()).id()))
                { b.printerCompatible.setChecked(false); b.printerEnhancedTypography.setChecked(false); }
              capabilities();
            }));
    b.printerPaper.setOnItemSelectedListener(selected(() -> {
      if (!filling && vm.draft != null
          && (b.printerPaper.getSelectedItemPosition() == 1 ? 80 : 58) != vm.draft.paperWidth)
        b.printerEnhancedTypography.setChecked(false);
    }));
    b.printerEndpoint.addTextChangedListener(
        new android.text.TextWatcher() {
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          public void onTextChanged(CharSequence s, int start, int before, int count) {
            if (!filling) { b.printerCompatible.setChecked(false); b.printerEnhancedTypography.setChecked(false); }
          }

          public void afterTextChanged(android.text.Editable e) {}
        });
    b.printerPort.addTextChangedListener(new android.text.TextWatcher() {
      public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
      public void onTextChanged(CharSequence s,int start,int before,int count) {
        if (!filling) b.printerEnhancedTypography.setChecked(false);
      }
      public void afterTextChanged(android.text.Editable e) {}
    });
    b.addPrinter.setOnClickListener(x -> edit(new PrinterProfile()));
    b.cancelPrinter.setOnClickListener(
        x -> {
          stopDiscovery();
          vm.cancelEditing();
          renderEditing();
        });
    b.savePrinter.setOnClickListener(
        x -> {
          if (!vm.available()) { vm.message.setValue(dev.techlabs.staffplatform.printing.auth.PrinterAccess.DENIED); return; }
          try {
            capture();
            PrinterProfile submitted = vm.draft.copy();
            submitted.name = submitted.name.trim();
            submitted.endpoint = submitted.endpoint.trim();
            submitted.timezone = submitted.timezone.trim();
            submitted.validate();
            vm.save(submitted, false);
            stopDiscovery();
          } catch (Exception e) {
            b.discoveryStatus.setText(e.getMessage());
          }
        });
    b.discoverPrinters.setOnClickListener(x -> startDiscovery());
    b.stopPrinterDiscovery.setOnClickListener(
        x -> {
          stopDiscovery();
          b.discoveryStatus.setText("Discovery cancelled");
        });
    b.bluetoothSettings.setOnClickListener(
        x -> {
          try {
            startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
          } catch (Exception e) {
            b.discoveryStatus.setText("Bluetooth settings unavailable");
          }
        });
    vm.authorizationChanged.observe(getViewLifecycleOwner(), ignored -> {
      if (!vm.available()) {
        stopDiscovery();
        vm.cancelEditing();
      }
      boolean busy = Boolean.TRUE.equals(vm.busy.getValue());
      b.addPrinter.setEnabled(!busy && vm.available());
      b.savePrinter.setEnabled(!busy && vm.available());
      renderEditing();
      renderList(vm.profiles.getValue());
    });
    vm.profiles.observe(getViewLifecycleOwner(), this::renderList);
    vm.message.observe(getViewLifecycleOwner(), s -> b.printerMessage.setText(s));
    vm.busy.observe(
        getViewLifecycleOwner(),
        busy -> {
          b.printerProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
          b.addPrinter.setEnabled(!busy && vm.available());
          b.savePrinter.setEnabled(!busy && vm.available());
          renderList(vm.profiles.getValue());
        });
    if (vm.editing && vm.draft != null) fill();
    renderEditing();
  }

  private void spinner(Spinner s, String[] choices) {
    ArrayAdapter<String> a =
        new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item, choices);
    a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    s.setAdapter(a);
  }

  private AdapterView.OnItemSelectedListener selected(Runnable r) {
    return new AdapterView.OnItemSelectedListener() {
      public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
        r.run();
      }

      public void onNothingSelected(AdapterView<?> p) {}
    };
  }

  private void edit(PrinterProfile p) {
    if (!vm.available() || Boolean.TRUE.equals(vm.busy.getValue())) return;
    stopDiscovery();
    vm.beginEditing(p);
    if (!vm.editing) return;
    fill();
    renderEditing();
  }

  private void fill() {
    filling = true;
    PrinterProfile p = vm.draft;
    b.printerName.setText(p.name);
    b.printerEndpoint.setText(p.endpoint);
    b.printerPort.setText(vm.draftPortText == null ? String.valueOf(p.port) : vm.draftPortText);
    b.printerTimezone.setText(p.timezone);
    b.printerTransport.setSelection("LAN".equals(p.type) ? 0 : "CLASSIC".equals(p.type) ? 1 : 2);
    b.printerDriver.setSelection(
        java.util.stream.IntStream.range(0, drivers.size())
            .filter(index -> drivers.get(index).id().equals(p.driver))
            .findFirst()
            .orElse(0));
    b.printerPaper.setSelection(p.paperWidth == 80 ? 1 : 0);
    b.printerAssignment.setSelection("FOH".equals(p.assignment) ? 1 : 0);
    b.printerDocketFormat.setSelection("DETAILED_PICKUP".equals(p.docketFormat) ? 2 : "DETAILED_ONLINE".equals(p.docketFormat) ? 1 : 0);
    b.printerEnabled.setChecked(p.enabled);
    b.printerCompatible.setChecked(p.compatibilityConfirmed);
    b.printerEnhancedTypography.setChecked(p.tmM30iiTypographyConfirmed);
    b.printerIdentity.setText(
        "Manufacturer: "
            + p.manufacturer
            + "\nModel: "
            + p.model
            + "\nDiscovered services: "
            + (p.discoveredServices.isEmpty() ? "Unknown" : p.discoveredServices)
            + "\n"
            + "Name and endpoint are editable; capabilities below are driver-declared, not"
            + " device-verified.");
    filling = false;
    capabilities();
  }

  private void capture() {
    if (b == null || vm.draft == null) return;
    PrinterProfile p = vm.draft;
    p.name = b.printerName.getText().toString();
    p.endpoint = b.printerEndpoint.getText().toString();
    vm.draftPortText = b.printerPort.getText().toString();
    try {
      p.port = Integer.parseInt(vm.draftPortText);
    } catch (NumberFormatException e) {
      p.port = 0;
    }
    p.timezone = b.printerTimezone.getText().toString();
    p.type = new String[] {"LAN", "CLASSIC", "BLE"}[b.printerTransport.getSelectedItemPosition()];
    p.driver = drivers.get(b.printerDriver.getSelectedItemPosition()).id();
    p.paperWidth = b.printerPaper.getSelectedItemPosition() == 1 ? 80 : 58;
    p.assignment = b.printerAssignment.getSelectedItemPosition() == 1 ? "FOH" : "Kitchen";
    p.docketFormat = new String[] {"KITCHEN", "DETAILED_ONLINE", "DETAILED_PICKUP"}[b.printerDocketFormat.getSelectedItemPosition()];
    p.enabled = b.printerEnabled.isChecked();
    p.compatibilityConfirmed = b.printerCompatible.isChecked();
    p.tmM30iiTypographyConfirmed = b.printerEnhancedTypography.isChecked();
  }

  private void capabilities() {
    if (b == null) return;
    PrinterDriver driver = drivers.get(b.printerDriver.getSelectedItemPosition());
    boolean esc = driver.capabilities().text;
    boolean ble = b.printerTransport.getSelectedItemPosition() == 2;
    b.printerPaper.setEnabled(esc && !ble);
    b.printerCompatible.setEnabled(esc && !ble);
    b.printerPort.setVisibility(
        b.printerTransport.getSelectedItemPosition() == 0 ? View.VISIBLE : View.GONE);
    b.bluetoothSettings.setVisibility(
        b.printerTransport.getSelectedItemPosition() == 0 ? View.GONE : View.VISIBLE);
    b.printerCapabilities.setText(
        ble
            ? "BLE discovery supported. GATT printing and connection tests unsupported until a"
                + " compatible driver is added."
            : esc
                ? driver.capabilities().description
                : "Profile can be saved. Physical test printing disabled until a compatible driver"
                    + " is selected and confirmed.");
  }

  private void renderEditing() {
    if (b == null) return;
    b.printerEditor.setVisibility(vm.editing ? View.VISIBLE : View.GONE);
    b.printerList.setVisibility(vm.editing ? View.GONE : View.VISIBLE);
    b.addPrinter.setVisibility(vm.editing ? View.GONE : View.VISIBLE);
  }

  private void renderList(List<PrinterProfile> list) {
    if (b == null) return;
    b.printerList.removeAllViews();
    if (list == null || list.isEmpty()) {
      TextView t = new TextView(requireContext());
      t.setText(
          "No configured printers. Add a profile; a saved profile is not proof of connectivity.");
      b.printerList.addView(t);
      return;
    }
    boolean busy = Boolean.TRUE.equals(vm.busy.getValue()) || !vm.available();
    for (PrinterProfile p : list) {
      View profile = getLayoutInflater().inflate(R.layout.item_dashboard_printer,b.printerList,false);
      LinearLayout row = profile.findViewById(R.id.profileActions);
      TextView info = profile.findViewById(R.id.profileInfo);
      String stamp =
          p.diagnosticAt == 0
              ? "Never"
              : DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss z")
                  .withZone(ZoneId.of(p.timezone))
                  .format(Instant.ofEpochMilli(p.diagnosticAt));
      info.setText(
          p.name
              + "\n"
              + p.type
              + " · "
              + p.endpoint
              + ("LAN".equals(p.type) ? ":" + p.port : "")
              + "\nDriver: "
              + new PrinterDriverRegistry().get(p.driver).label()
              + "\n"
              + p.assignment
              + " · "
              + (p.enabled ? "Enabled" : "Disabled")
              + " · Independent destination member (no default/automatic routing)\n"
              + "Last diagnostic: "
              + p.lastDiagnostic
              + "\n"
              + stamp);

      button(row, "Edit", busy, () -> edit(p));
      button(
          row,
          "Test Connection",
          busy || !p.enabled || "BLE".equals(p.type),
          () -> diagnose(p, false));
      button(
          row,
          "Print Test Docket",
          busy || !new PrinterDriverRegistry().get(p.driver).canPrint(p),
          () -> showPrinterDiagnostics(p));
      button(
          row,
          p.enabled ? "Disable" : "Enable",
          busy,
          () -> {
            PrinterProfile copy = p.copy();
            copy.enabled = !copy.enabled;
            vm.save(copy, false);
          });
      button(
          row,
          "Remove",
          busy,
          () ->
              new MaterialAlertDialogBuilder(requireContext())
                  .setTitle("Remove " + p.name + "?")
                  .setNegativeButton("Cancel", null)
                  .setPositiveButton("Remove", (d, w) -> vm.save(p, true))
                  .show());
      b.printerList.addView(profile);
    }
  }

  private void button(LinearLayout row, String title, boolean disabled, Runnable action) {
    com.google.android.material.button.MaterialButton button =
        (com.google.android.material.button.MaterialButton)getLayoutInflater().inflate(R.layout.item_dashboard_action,row,false);
    button.setText(title);
    button.setMinHeight((int) (48 * getResources().getDisplayMetrics().density));
    button.setEnabled(!disabled);
    button.setOnClickListener(
        v -> {
          if (vm.available()) action.run();
        });
    row.addView(button, new LinearLayout.LayoutParams(-1, -2));
  }

  private void showPrinterDiagnostics(PrinterProfile p) {
    String session = vm.diagnosticSession();
    if (session == null) return;
    View content=getLayoutInflater().inflate(R.layout.dialog_printer_diagnostics,null,false);
    ((TextView)content.findViewById(R.id.diagnosticPrinter)).setText(p.name+" · "+p.paperWidth+" mm");
    RadioGroup choices=content.findViewById(R.id.diagnosticChoices);
    CheckBox confirm=content.findViewById(R.id.diagnosticConfirmModel);
    View modeSection = content.findViewById(R.id.diagnosticModeSection);
    RadioGroup modes = content.findViewById(R.id.diagnosticColumnModes);
    androidx.appcompat.app.AlertDialog dialog=new MaterialAlertDialogBuilder(requireContext())
        .setTitle("Printer diagnostics").setView(content)
        .setNegativeButton("Cancel",null)
        .setPositiveButton("Print test docket",null).create();
    dialog.setOnShowListener(ignored -> {
      Button print=dialog.getButton(android.app.Dialog.BUTTON_POSITIVE);
      Runnable update = () -> {
        int choice = choices.getCheckedRadioButtonId();
        boolean comparison = choice == R.id.diagnosticComparison;
        boolean requiresConfirmation = comparison || choice == R.id.diagnosticTypography;
        confirm.setVisibility(requiresConfirmation ? View.VISIBLE : View.GONE);
        modeSection.setVisibility(comparison ? View.VISIBLE : View.GONE);
        print.setEnabled((!requiresConfirmation || confirm.isChecked())
            && (!comparison || modes.getCheckedRadioButtonId() != View.NO_ID));
      };
      choices.setOnCheckedChangeListener((group,id) -> update.run());
      modes.setOnCheckedChangeListener((group,id) -> update.run());
      confirm.setOnCheckedChangeListener((button,checked) -> update.run());
      print.setOnClickListener(v -> {
        int choice = choices.getCheckedRadioButtonId();
        ColumnMode comparison = null;
        if (choice == R.id.diagnosticComparison) {
          int mode = modes.getCheckedRadioButtonId();
          if (mode == View.NO_ID) return;
          comparison = mode == R.id.diagnosticStandardColumns ? ColumnMode.STANDARD : ColumnMode.ALTERNATE;
        }
        dialog.dismiss();
        diagnose(p, true, choice == R.id.diagnosticTypography, confirm.isChecked(), session, comparison);
      });
      update.run();
    });
    dialog.show();
  }

  private void diagnose(PrinterProfile p, boolean print) {
    diagnose(p, print, false, false, null, null);
  }

  private void diagnose(PrinterProfile p, boolean print, boolean calibration, boolean confirmed, String expectedSession, ColumnMode comparison) {
    if (!vm.available()) return;
    String[] required = "LAN".equals(p.type) ? lanPermissions()
        : android.os.Build.VERSION.SDK_INT >= 31
            ? new String[]{android.Manifest.permission.BLUETOOTH_CONNECT} : new String[0];
    if (!ensurePermissions(required)) return;
    vm.diagnose(p, print, calibration, confirmed, expectedSession, comparison);
  }

  private void startDiscovery() {
    if (b == null || !vm.available() || !vm.editing || vm.draft == null) return;
    if (!ensurePermissions("LAN".equals(vm.draft.type)
        ? lanPermissions() : BluetoothPrinterDiscovery.permissions())) return;
    capture();
    stopDiscovery();
    seen.clear();
    b.discoveredPrinters.removeAllViews();
    discovery = vm.discovery(vm.draft.type);
    discovery.start(
        device -> {
          if (!isAdded()) return;
          requireActivity()
              .runOnUiThread(
                  () -> {
                    if (b == null
                        || !vm.available()
                        || !vm.editing
                        || !seen.add(device.type + device.identifier + device.port)) return;
                    button(
                        b.discoveredPrinters,
                        device.toString(),
                        false,
                        () -> {
                          capture();
                          vm.draft.name = device.name;
                          vm.draft.endpoint = device.identifier;
                          if (device.port > 0) {
                            vm.draft.port = device.port;
                            vm.draftPortText = Integer.toString(device.port);
                          }
                          vm.draft.discoveredServices = device.services;
                          vm.draft.driver = "unsupported";
                          vm.draft.compatibilityConfirmed = false;
                          vm.draft.tmM30iiTypographyConfirmed = false;
                          stopDiscovery();
                          fill();
                        });
                  });
        },
        s -> {
          if (isAdded())
            requireActivity()
                .runOnUiThread(
                    () -> {
                      if (b != null) b.discoveryStatus.setText(s);
                    });
        });
  }

  private void stopDiscovery() {
    if (discovery != null) discovery.stop();
    discovery = null;
  }

  @Override
  public void onViewStateRestored(Bundle state) {
    super.onViewStateRestored(state);
    // The retained draft is authoritative; hierarchy restoration must not clear compatibility.
    if (vm.editing && vm.draft != null) fill();
  }

  @Override
  public void onStop() {
    if (vm != null && vm.editing) capture();
    stopDiscovery();
    super.onStop();
  }

  @Override
  public void onDestroyView() {
    if (vm != null && vm.editing) capture();
    stopDiscovery();
    b = null;
    super.onDestroyView();
  }
}
