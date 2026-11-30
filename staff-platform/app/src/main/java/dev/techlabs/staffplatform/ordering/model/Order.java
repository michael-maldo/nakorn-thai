package dev.techlabs.staffplatform.ordering.model;

import java.util.*;

/** Server snapshots. UI never edits these objects or rebuilds them from the current menu. */
public final class Order {
  public String refundStatus;
  public boolean paymentReviewRequired;
  public final String id,
      reference,
      status,
      currency,
      createdAt,
      estimatedReadyAt,
      paidAt,
      cancellationReason,
      customerName,
      phone,
      email,
      fulfilment,
      paymentReference,
      notes,
      paymentMethod,
      paymentStatus;
  public final long totalMinor, version;
  public final Long subtotalMinor;
  public FinancialSnapshot financialSnapshot;
  public final List<Line> items;
  private List<OrderCombo> comboLines;

  public List<OrderCombo> comboLines() {
    return comboLines == null ? Collections.emptyList() : Collections.unmodifiableList(comboLines);
  }

  public Order(
      String id,
      String reference,
      String status,
      long version,
      String paymentMethod,
      String paidAt,
      List<Line> items) {
    this.id = id;
    this.reference = reference;
    this.status = status;
    this.version = version;
    this.paymentMethod = paymentMethod;
    this.paidAt = paidAt;
    this.items = Collections.unmodifiableList(new ArrayList<>(items));
    currency = "AUD";
    createdAt = null;
    estimatedReadyAt = null;
    cancellationReason = null;
    customerName = null;
    phone = null;
    email = null;
    fulfilment = null;
    paymentReference = null;
    notes = null;
    totalMinor = 0;
    subtotalMinor = null;
    paymentStatus = null;
  }

  public static final class FinancialSnapshot {
    public Long baseTotalMinor, holidaySurchargeMinor;
    public java.math.BigDecimal holidaySurchargePercentage;
    public String holidayDefinitionId, holidayName, holidayApplicableDate;
  }

  public static final class Line {
    public String id, dishName, variationName;
    public int quantity;
    public long unitPriceMinor;
    public Long lineTotalMinor;
    public List<Option> selectedOptions;
  }

  public static final class Option {
    public String optionGroupName, optionName;
    public int quantity;
    public long priceDeltaMinor;
  }

  public boolean needsPayment() {
    return !"PAY_AT_RESTAURANT".equals(paymentMethod)
        && (paidAt == null || paymentReviewRequired || refundStatus != null && !"NONE".equals(refundStatus));
  }

  public List<String> actions(String role) {
    boolean staff = "ADMIN".equals(role) || "FOH".equals(role) || "BOH".equals(role);
    List<String> actions = new ArrayList<>();
    if (staff && "NEW".equals(status)) actions.add("ACCEPTED");
    if (staff && "ACCEPTED".equals(status)) actions.add("PREPARING");
    if (staff && "PREPARING".equals(status)) actions.add("READY");
    if (staff && "READY".equals(status)) actions.add("COMPLETED");
    if ("ADMIN".equals(role) && Arrays.asList("NEW", "ACCEPTED", "PREPARING", "READY").contains(status))
      actions.add("CANCELLED");
    return actions;
  }
}
