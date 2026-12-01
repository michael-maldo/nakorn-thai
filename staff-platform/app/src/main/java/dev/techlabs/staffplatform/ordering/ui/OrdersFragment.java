package dev.techlabs.staffplatform.ordering.ui;

import android.os.Bundle;
import android.view.*;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import dev.techlabs.staffplatform.R;
import dev.techlabs.staffplatform.MainActivity;
import dev.techlabs.staffplatform.databinding.*;
import dev.techlabs.staffplatform.ordering.monitoring.BoardState;
import com.google.android.material.tabs.TabLayout;
import java.util.*;

public final class OrdersFragment extends Fragment {
  private static final String[] STATES = dev.techlabs.staffplatform.shared.dashboard.DashboardPresentation.STATES;
  private FragmentOrderBoardBinding binding;
  private final List<ViewOrderColumnBinding> columns = new ArrayList<>();
  private final List<OrderAdapter> adapters = new ArrayList<>();
  private int selected;
  private OrdersViewModel vm;
  private boolean wide;
  private Boolean compactHeader;
  private dev.techlabs.staffplatform.shared.dashboard.QueueSummaries summaries;
  private String printNotice = "";
  private String automaticPrintNotice = "";

  @Override
  public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle saved) {
    binding = FragmentOrderBoardBinding.inflate(inflater, parent, false);
    return binding.getRoot();
  }

  @Override
  public void onViewCreated(View view, Bundle saved) {
    vm =
        new ViewModelProvider(requireActivity(), ((MainActivity) requireActivity()).ordersFactory())
            .get(OrdersViewModel.class);
    selected = saved == null ? 0 : saved.getInt("statusTab", 0);
    summaries=new dev.techlabs.staffplatform.shared.dashboard.QueueSummaries(binding.orderSummaries,index->{
      if(binding!=null && binding.statusTabs.getTabAt(index)!=null)binding.statusTabs.getTabAt(index).select();
    });
    binding.getRoot().addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
      if(binding==null || v!=binding.getRoot())return;
      boolean next=dev.techlabs.staffplatform.shared.dashboard.DashboardPresentation.compact((b-t)/getResources().getDisplayMetrics().density,getResources().getConfiguration().fontScale);
      if(compactHeader==null || compactHeader!=next){compactHeader=next;binding.ordersHeader.setExpanded(!next,false);}
    });
    for (int i = 0; i < 4; i++) {
      ViewOrderColumnBinding column =
          ViewOrderColumnBinding.inflate(getLayoutInflater(), binding.columns, false);
      columns.add(column);
      column.orderList.setId(
          new int[] {
                R.id.orderListNew,
                R.id.orderListAccepted,
                R.id.orderListPreparing,
                R.id.orderListReady
              }
              [i]);
      android.widget.LinearLayout.LayoutParams params =
          new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
      int gutter = getResources().getDimensionPixelSize(R.dimen.ord_board_gutter);
      params.setMargins(i == 0 ? 0 : gutter / 2, 0, i == 3 ? 0 : gutter - gutter / 2, 0);
      binding.columns.addView(column.getRoot(), params);
      OrderAdapter adapter =
          new OrderAdapter(
              "BOH".equals(vm.role()),
              id -> {
                if (getParentFragmentManager().findFragmentByTag("order") == null)
                  OrderDetailDialog.create(id).show(getParentFragmentManager(), "order");
              });
      adapters.add(adapter);
      column.orderList.setLayoutManager(new LinearLayoutManager(requireContext()));
      column.orderList.setAdapter(adapter);
      binding.statusTabs.addTab(binding.statusTabs.newTab().setText(dev.techlabs.staffplatform.shared.dashboard.QueueSummaries.LABELS[i]));
    }
    binding.statusTabs.addOnTabSelectedListener(
        new TabLayout.OnTabSelectedListener() {
          public void onTabSelected(TabLayout.Tab tab) {
            selected = tab.getPosition();
            layoutColumns();
          }

          public void onTabUnselected(TabLayout.Tab tab) {}

          public void onTabReselected(TabLayout.Tab tab) {}
        });
    binding.statusTabs.getTabAt(selected).select();
    binding.columns.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> {
          boolean next = dev.techlabs.staffplatform.shared.dashboard.DashboardPresentation.wideQueues((r-l)/getResources().getDisplayMetrics().density,getResources().getConfiguration().fontScale);
          if (next != wide) {
            wide = next;
            layoutColumns();
          }
        });
    layoutColumns();
    binding.refresh.setOnClickListener(v -> vm.refresh());
    binding.retainedDrafts.setOnClickListener(
        v -> {
          if (getParentFragmentManager().findFragmentByTag("retainedDrafts") == null)
            new RetainedDraftsDialog().show(getParentFragmentManager(), "retainedDrafts");
        });
    vm.state.observe(getViewLifecycleOwner(), this::render);
    vm.automaticPrintingStatus.observe(getViewLifecycleOwner(), value -> {
      automaticPrintNotice = value == null ? "" : value;
      if (vm.state.getValue() != null) render(vm.state.getValue());
    });
    vm.printingStatus.observe(getViewLifecycleOwner(), value -> {
      printNotice = value == null ? "" : value;
      if (vm.state.getValue() != null) render(vm.state.getValue());
    });
  }

  private void layoutColumns() {
    if (binding == null) return;
    binding.statusTabs.setVisibility(wide ? View.GONE : View.VISIBLE);
    if(summaries!=null)summaries.selected(selected);
    int gutter = getResources().getDimensionPixelSize(R.dimen.ord_board_gutter);
    for (int i = 0; i < columns.size(); i++) {
      View column = columns.get(i).getRoot();
      android.widget.LinearLayout.LayoutParams params =
          (android.widget.LinearLayout.LayoutParams) column.getLayoutParams();
      int left = wide && i > 0 ? gutter / 2 : 0, right = wide && i < 3 ? gutter - gutter / 2 : 0;
      if (params.leftMargin != left || params.rightMargin != right) {
        params.setMargins(left, 0, right, 0);
        column.setLayoutParams(params);
      }
      column.setVisibility(wide || selected == i ? View.VISIBLE : View.GONE);
    }
  }

  private void render(BoardState state) {
    binding.refresh.setEnabled(!state.loading && !state.busy);
    int retained = vm.orphanDrafts().size();
    binding.retainedDrafts.setVisibility(retained == 0 ? View.GONE : View.VISIBLE);
    binding.retainedDrafts.setText(getString(R.string.ord_dashboard_retained,retained));
    // Connection and last-sync status stay in the persistent shell; avoid a duplicate
    // healthy-status row above the board or a layout jump on every polling cycle.
    binding.connection.setVisibility(state.orders.size() == 200 ? View.VISIBLE : View.GONE);
    binding.connection.setText(R.string.ord_queue_limit_notice);
    binding.boardMessage.setText(
        (state.busy ? "Saving… " : "")
            + (state.error == null ? "" : state.error + " ")
            + (state.notice == null ? "" : state.notice)
            + (automaticPrintNotice.isEmpty() ? "" : " " + automaticPrintNotice)
            + (printNotice.isEmpty() ? "" : " " + printNotice)
            + (state.blocked ? " Refresh required before another action." : ""));
    boolean printProblem = automaticPrintNotice.contains("review required") || automaticPrintNotice.contains("paused")
        || printNotice.contains("failed") || printNotice.contains("uncertain")
        || printNotice.contains("unavailable") || printNotice.contains("No enabled")
        || printNotice.contains("Multiple enabled") || printNotice.contains("not enabled");
    binding.boardMessage.setBackgroundResource(state.error == null && !printProblem
        ? R.drawable.ord_tk_notice_info : R.drawable.ord_tk_notice_error);
    binding.boardMessage.setVisibility(
        binding.boardMessage.getText().length() == 0 ? View.GONE : View.VISIBLE);
    summaries.render(state);
    for (int i = 0; i < 4; i++) {
      List<dev.techlabs.staffplatform.ordering.model.Order> orders = state.column(STATES[i]);
      columns.get(i).columnHeading.setText(dev.techlabs.staffplatform.shared.dashboard.QueueSummaries.LABELS[i]);
      columns.get(i).getRoot().setBackgroundResource(dev.techlabs.staffplatform.shared.dashboard.QueueSummaries.SURFACES[i]);
      columns.get(i).columnCount.setText(String.valueOf(orders.size()));
      columns
          .get(i)
          .columnCount
          .setContentDescription(getString(R.string.ord_order_column_count, getString(dev.techlabs.staffplatform.shared.dashboard.QueueSummaries.LABELS[i]), orders.size()));
      binding.statusTabs.getTabAt(i).setText(getString(R.string.ord_dashboard_tab_count,getString(dev.techlabs.staffplatform.shared.dashboard.QueueSummaries.LABELS[i]),orders.size()));
      adapters.get(i).submitList(orders);
      columns.get(i).emptyColumn.setText(getString(R.string.ord_dashboard_no_orders,getString(dev.techlabs.staffplatform.shared.dashboard.QueueSummaries.LABELS[i]).toLowerCase(Locale.getDefault())));
      columns.get(i).emptyColumn.setVisibility(orders.isEmpty() ? View.VISIBLE : View.GONE);
    }
  }

  @Override
  public void onSaveInstanceState(Bundle out) {
    out.putInt("statusTab", selected);
    super.onSaveInstanceState(out);
  }

  @Override
  public void onDestroyView() {
    for (ViewOrderColumnBinding column : columns) column.orderList.setAdapter(null);
    columns.clear();
    adapters.clear();
    binding = null;
    printNotice = "";
    automaticPrintNotice = "";
    summaries=null;compactHeader=null;
    super.onDestroyView();
  }
}
