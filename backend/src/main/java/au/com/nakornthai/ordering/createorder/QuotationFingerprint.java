package au.com.nakornthai.ordering.createorder;

import au.com.nakornthai.ordering.infrastructure.OrderFinancialSnapshot;
import au.com.nakornthai.ordering.infrastructure.OrderComboSnapshot;
import au.com.nakornthai.ordering.infrastructure.OrderItemJpaEntity;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.List;

/** Canonical, length-delimited representation of the server-priced cart and pricing policy. */
public final class QuotationFingerprint {
    private QuotationFingerprint() {}

    public static byte[] calculate(List<OrderItemJpaEntity> items, OrderFinancialSnapshot financial,
                                   long totalMinor, String currency, boolean surchargeEnabled) {
        return calculate(items, financial, totalMinor, currency, surchargeEnabled, List.of());
    }

    public static byte[] calculate(List<OrderItemJpaEntity> items, OrderFinancialSnapshot financial,
                                   long totalMinor, String currency, boolean surchargeEnabled,
                                   List<OrderComboSnapshot> combos) {
        try {
            var buffer = new ByteArrayOutputStream();
            var out = new DataOutputStream(buffer);
            out.writeUTF("nakorn-quotation-pricing-v1");
            out.writeBoolean(surchargeEnabled);
            out.writeUTF(currency);
            out.writeLong(financial.baseTotalMinor());
            out.writeUTF(financial.holidayDefinitionId() == null ? "" : financial.holidayDefinitionId().toString());
            out.writeUTF(financial.holidayName() == null ? "" : financial.holidayName());
            out.writeUTF(financial.holidaySurchargePercentage().setScale(2).toPlainString());
            out.writeLong(financial.holidaySurchargeMinor());
            out.writeUTF(financial.holidayApplicableDate().toString());
            out.writeLong(totalMinor);
            var sorted = items.stream().sorted(Comparator.comparing(QuotationFingerprint::itemKey)).toList();
            out.writeInt(sorted.size());
            for (var item : sorted) {
                out.writeUTF(item.getCollectionId().toString());
                out.writeUTF(item.getVariationId().toString());
                out.writeInt(item.getQuantity());
                out.writeLong(item.getUnitPriceMinor());
                out.writeLong(item.getVariationBasePriceMinor());
                out.writeBoolean(item.getCollectionPriceOverrideMinor() != null);
                if (item.getCollectionPriceOverrideMinor() != null) out.writeLong(item.getCollectionPriceOverrideMinor());
                var options = item.getSelectedOptions().stream()
                        .sorted(Comparator.comparing(option -> option.getOptionId().toString())).toList();
                out.writeInt(options.size());
                for (var option : options) {
                    out.writeUTF(option.getOptionId().toString());
                    out.writeInt(option.getQuantity());
                    out.writeLong(option.getPriceDeltaMinor());
                }
            }
            if (!combos.isEmpty()) {
                out.writeUTF("combo-lines-v1");
                out.writeInt(combos.size());
                for (var combo : combos.stream().sorted(Comparator.comparing(OrderComboSnapshot::comboId)).toList()) {
                    out.writeUTF(combo.comboId().toString());
                    out.writeUTF(combo.name());
                    out.writeInt(combo.quantity());
                    out.writeLong(combo.standardUnitPriceMinor());
                    out.writeBoolean(combo.overridePriceMinor() != null);
                    if (combo.overridePriceMinor() != null) out.writeLong(combo.overridePriceMinor());
                    out.writeLong(combo.unitPriceMinor());
                    out.writeLong(combo.savingsMinor());
                    out.writeInt(combo.components().size());
                    for (var component : combo.components()) {
                        out.writeUTF(component.componentId().toString());
                        out.writeUTF(component.itemId().toString());
                        out.writeUTF(component.itemName());
                        out.writeUTF(component.variationId().toString());
                        out.writeUTF(component.variationName());
                        out.writeUTF(component.collectionId().toString());
                        out.writeUTF(component.collectionName());
                        out.writeInt(component.quantityPerCombo());
                        out.writeLong(component.unitPriceMinor());
                        out.writeInt(component.options().size());
                        for (var option : component.options().stream().sorted(Comparator.comparing(OrderComboSnapshot.Option::optionId)).toList()) {
                            out.writeUTF(option.optionId().toString());
                            out.writeUTF(option.groupName());
                            out.writeUTF(option.name());
                            out.writeLong(option.deltaMinor());
                            out.writeInt(option.quantityPerComponent());
                        }
                    }
                }
            }
            out.flush();
            return MessageDigest.getInstance("SHA-256").digest(buffer.toByteArray());
        } catch (IOException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Unable to fingerprint quotation", ex);
        }
    }

    private static String itemKey(OrderItemJpaEntity item) {
        return item.getCollectionId() + ":" + item.getVariationId() + ":" + item.getSelectedOptions().stream()
                .sorted(Comparator.comparing(option -> option.getOptionId().toString()))
                .map(option -> option.getOptionId() + ":" + option.getQuantity())
                .collect(java.util.stream.Collectors.joining(","));
    }
}
