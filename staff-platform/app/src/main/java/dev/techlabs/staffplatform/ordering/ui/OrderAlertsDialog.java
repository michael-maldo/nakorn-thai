package dev.techlabs.staffplatform.ordering.ui;

import android.app.Dialog;
import android.os.Bundle;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import dev.techlabs.staffplatform.MainActivity;
import dev.techlabs.staffplatform.R;

/** Acknowledgement is available from every authenticated screen. */
public final class OrderAlertsDialog extends DialogFragment {
  @Override public Dialog onCreateDialog(Bundle saved) {
    MainActivity activity = (MainActivity) requireActivity();
    OrdersViewModel vm = new ViewModelProvider(activity, activity.ordersFactory()).get(OrdersViewModel.class);
    androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
        .setTitle(R.string.ord_dashboard_alert_title)
        .setMessage(getString(R.string.ord_dashboard_alert_body, 0))
        .setPositiveButton(R.string.ord_label_acknowledge_alert, (d, w) -> vm.acknowledge())
        .setNeutralButton(R.string.ord_dashboard_view_orders, (d, w) -> activity.navigateToOrders())
        .setNegativeButton(R.string.ord_dashboard_close, null).create();
    vm.state.observe(this, state ->
        dialog.setMessage(getString(R.string.ord_dashboard_alert_body, state.unacknowledged)));
    return dialog;
  }
}
