package au.com.nakornthai.ordering.createorder;

import au.com.nakornthai.ordering.infrastructure.OrderFinancialSnapshot;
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
