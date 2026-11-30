package au.com.nakornthai.ordering.infrastructure;

import java.util.List;
import java.util.UUID;

/** Catalogue-independent purchase record. Component values describe fulfilment and standard value. */
public record OrderComboSnapshot(UUID comboId, String name, int quantity,
        long standardUnitPriceMinor, Long overridePriceMinor, long unitPriceMinor,
        long standardTotalMinor, long lineTotalMinor, long savingsMinor, String currency,
        List<Component> components) {
    public OrderComboSnapshot { components = List.copyOf(components); }

    public int expandedComponents() {
        return components.stream().mapToInt(Component::quantity).sum();
    }

    public int expandedOptions() {
        return components.stream().flatMap(component -> component.options().stream()).mapToInt(Option::quantity).sum();
    }

    public record Component(UUID componentId, UUID itemId, String itemName, UUID variationId,
            String variationName, UUID collectionId, String collectionName,
            int quantityPerCombo, int quantity, long unitPriceMinor, long lineTotalMinor, List<Option> options) {
        public Component { options = List.copyOf(options); }
    }

    public record Option(UUID optionId, String groupName, String name, long deltaMinor,
            int quantityPerComponent, int quantity) {}
}
