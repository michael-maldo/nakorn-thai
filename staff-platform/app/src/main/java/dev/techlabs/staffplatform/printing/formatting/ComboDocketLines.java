package dev.techlabs.staffplatform.printing.formatting;

import dev.techlabs.staffplatform.ordering.model.OrderCombo;
import java.util.function.BiConsumer;

/** Shared preparation presentation. Quantities are already expanded by the backend. */
final class ComboDocketLines {
  private ComboDocketLines() {}

  static String heading(OrderCombo combo) {
    return combo.quantity + " x " + combo.name;
  }

  static void preparation(OrderCombo combo, BiConsumer<String, String> emit) {
    for (OrderCombo.Component component : combo.components()) {
      emit.accept("    " + component.quantity + " x " + component.itemName, "    ");
      if (present(component.variationName)) emit.accept("        " + component.variationName, "        ");
      for (OrderCombo.Option option : component.options()) {
        String group = present(option.groupName) ? " (" + option.groupName + ")" : "";
        String perItem = component.quantity > 1 ? " [" + option.quantityPerComponent + " per item]" : "";
        emit.accept("        + " + option.quantity + " x " + option.name + group + perItem, "        ");
      }
    }
  }

  private static boolean present(String value) {
    return value != null && !value.isEmpty();
  }
}
