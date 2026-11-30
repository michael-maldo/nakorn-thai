package dev.techlabs.staffplatform.ordering.ui;

import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.ordering.model.OrderCombo;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class OrderPresentation {
  private OrderPresentation() {}

  public static String time(String instant) {
    try {
      return DateTimeFormatter.ofPattern("dd MMM HH:mm:ss", Locale.forLanguageTag("en-AU"))
          .withZone(ZoneId.of("Australia/Melbourne"))
          .format(Instant.parse(instant));
    } catch (Exception invalid) {
      return "—";
    }
  }

  public static String items(Order order) {
    return items(order, false, false);
  }

  private static String items(Order order, boolean expanded, boolean showPrices) {
    StringBuilder text = new StringBuilder();
    for (OrderCombo combo : order.comboLines()) {
      text.append(combo.quantity).append(" × ").append(combo.name);
      if (showPrices) text.append(" · $").append(money(combo.lineTotalMinor));
      text.append('\n');
      if (expanded) {
        for (OrderCombo.Component component : combo.components()) {
          text.append("    ").append(component.quantity).append(" × ").append(component.itemName);
          if (present(component.variationName)) text.append(" · ").append(component.variationName);
          text.append('\n');
          for (OrderCombo.Option option : component.options()) {
            text.append("        + ").append(option.quantity).append(" × ").append(option.name);
            if (present(option.groupName)) text.append(" (").append(option.groupName).append(')');
            if (component.quantity > 1) text.append(" · ").append(option.quantityPerComponent).append(" per item");
            text.append('\n');
          }
        }
        text.append('\n');
      }
    }
    for (Order.Line line : order.items) {
      text.append(line.quantity).append(" × ").append(line.dishName);
      if (line.variationName != null && !line.variationName.isEmpty())
        text.append(" · ").append(line.variationName);
      if (showPrices && !order.comboLines().isEmpty() && line.lineTotalMinor != null)
        text.append(" · $").append(money(line.lineTotalMinor));
      text.append("\n");
      if (line.selectedOptions != null)
        for (Order.Option option : line.selectedOptions)
          text.append("  + ")
              .append(option.quantity)
              .append(" × ")
              .append(option.optionName)
              .append(" ( ")
              .append(option.optionGroupName)
              .append(" )\n");
    }
    if (order.notes != null && !order.notes.isEmpty())
      text.append("Notes: ").append(order.notes).append("\n");
    return text.toString().trim();
  }

  private static boolean present(String value) {
    return value != null && !value.isEmpty();
  }

  private static String money(long minor) {
    return java.math.BigDecimal.valueOf(minor, 2).toPlainString();
  }

  public static String payment(Order order) {
    Order.FinancialSnapshot snapshot = order.financialSnapshot;
    String breakdown = "";
    if (snapshot != null && snapshot.holidaySurchargeMinor != null && snapshot.holidaySurchargeMinor > 0) {
      if (snapshot.baseTotalMinor != null) breakdown += "Subtotal $" + java.math.BigDecimal.valueOf(snapshot.baseTotalMinor, 2).toPlainString() + "\n";
      String name = snapshot.holidayName == null || snapshot.holidayName.trim().isEmpty() ? "Holiday" : snapshot.holidayName;
      String rate = snapshot.holidaySurchargePercentage == null ? "" : " (" + snapshot.holidaySurchargePercentage.stripTrailingZeros().toPlainString() + "%)";
      breakdown += name + " surcharge" + rate + " $" + java.math.BigDecimal.valueOf(snapshot.holidaySurchargeMinor, 2).toPlainString() + "\nTotal ";
    } else if (!order.comboLines().isEmpty()) {
      Long subtotal = snapshot != null && snapshot.baseTotalMinor != null ? snapshot.baseTotalMinor : order.subtotalMinor;
      if (subtotal != null) breakdown = "Subtotal $" + money(subtotal) + "\nTotal ";
    }
    return breakdown + String.format(
        Locale.forLanguageTag("en-AU"),
        "$%s AUD · %s · %s",
        java.math.BigDecimal.valueOf(order.totalMinor, 2).toPlainString(),
        order.paymentMethod == null ? "" : order.paymentMethod.replace('_', ' '),
        order.paidAt != null
            ? "Paid"
            : "PAY_AT_RESTAURANT".equals(order.paymentMethod)
                ? "Payment due at handover"
                : "Payment pending")
        + (order.paymentReviewRequired ? " · Financial review required" : "")
        + (order.refundStatus != null && !"NONE".equals(order.refundStatus)
            ? " · Refund: " + order.refundStatus.replace('_', ' ') : "");
  }

  public static String detail(Order order, String role) {
    String text =
        order.status
            + "\nPlaced "
            + time(order.createdAt)
            + "\nPickup "
            + time(order.estimatedReadyAt)
            + " (Melbourne)\n\n"
            + items(order, true, !"BOH".equals(role));
    if (!"BOH".equals(role)) {
      if (order.customerName != null) text += "\n\n" + order.customerName;
      if (order.phone != null) text += "\n" + order.phone;
      text += "\n\n" + payment(order);
    }
    if (order.cancellationReason != null) text += "\nCancellation: " + order.cancellationReason;
    return text;
  }

  public static String action(String operation) {
    switch (operation) {
      case "ACCEPTED":
        return "Accept order";
      case "PREPARING":
        return "Start preparation";
      case "READY":
        return "Mark ready";
      case "COMPLETED":
        return "Complete handover";
      case "CANCELLED":
        return "Cancel Order";
      case "PAYID":
        return "Confirm PayID receipt";
      case "PAYPAL":
        return "Check PayPal payment";
      default:
        return operation;
    }
  }

  public static String target(String operation) {
    switch (operation) {
      case "ACCEPTED": return "Accepted";
      case "PREPARING": return "Preparing";
      case "READY": return "Ready";
      case "COMPLETED": return "Completed";
      default: return operation;
    }
  }
}
