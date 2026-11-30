package dev.techlabs.staffplatform.ordering.model;

import java.util.Collections;
import java.util.List;

/** Purchased combination snapshot from the staff order API. */
public final class OrderCombo {
  public String comboId, name, currency;
  public int quantity;
  public long standardUnitPriceMinor, unitPriceMinor, standardTotalMinor, lineTotalMinor, savingsMinor;
  public Long overridePriceMinor;
  private List<Component> components;

  public List<Component> components() {
    return components == null ? Collections.emptyList() : Collections.unmodifiableList(components);
  }

  public static final class Component {
    public String componentId, itemId, itemName, variationId, variationName, collectionId, collectionName;
    public int quantityPerCombo;
    /** Total preparation units across the purchased combinations. */
    public int quantity;
    private List<Option> options;

    public List<Option> options() {
      return options == null ? Collections.emptyList() : Collections.unmodifiableList(options);
    }
  }

  public static final class Option {
    public String optionId, groupName, name;
    public long deltaMinor;
    public int quantityPerComponent;
    /** Total preparation units across the expanded component quantity. */
    public int quantity;
  }
}
