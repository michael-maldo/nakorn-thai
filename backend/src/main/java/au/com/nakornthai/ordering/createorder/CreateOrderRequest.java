package au.com.nakornthai.ordering.createorder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
public record CreateOrderRequest(
    @NotNull UUID requestId,
    @NotNull @Pattern(regexp="[a-f0-9]{64}") String trackingToken,
    @NotBlank @Size(max=100) String customerName,
    @NotBlank @Pattern(regexp="[+0-9() .-]{6,30}") String phone,
    @NotNull @Size(max=1000) String notes,
    @NotEmpty @Size(max=30) List<@Valid @NotNull Line> items, @Email @Size(max=254) String email, @Pattern(regexp="PAY_AT_RESTAURANT|PAYPAL|PAYID") String paymentMethod, UUID phoneVerificationId, @Size(max=256) String quotationToken) {
    public CreateOrderRequest(UUID requestId,String trackingToken,String customerName,String phone,String notes,List<Line> items, String email, String paymentMethod, UUID phoneVerificationId) { this(requestId,trackingToken,customerName,phone,notes,items,email,paymentMethod,phoneVerificationId,null); }
    public CreateOrderRequest(UUID requestId,String trackingToken,String customerName,String phone,String notes,List<Line> items) { this(requestId,trackingToken,customerName,phone,notes,items,null,null,null,null); }
    public record Line(UUID variationId, @Min(1) @Max(20)
                       @tools.jackson.databind.annotation.JsonDeserialize(using = au.com.nakornthai.menu.managecombo.ComboMealRequest.WholeQuantity.class)
                       int quantity,
                       @Min(0) Long expectedUnitPriceMinor, UUID collectionId,
                       @Size(max=100) List<@Valid @NotNull SelectedOption> selectedOptions, UUID comboId) {
        public Line(UUID variationId, int quantity, long expectedUnitPriceMinor, UUID collectionId, List<SelectedOption> selectedOptions) {
            this(variationId, quantity, expectedUnitPriceMinor, collectionId, selectedOptions, null);
        }
        @com.fasterxml.jackson.annotation.JsonAnySetter
        void rejectUnknownField(String name, tools.jackson.databind.JsonNode value) {
            throw new IllegalArgumentException("Unknown order line field: " + name);
        }
        @com.fasterxml.jackson.annotation.JsonIgnore
        @AssertTrue(message = "Supply either a combo ID or an ordinary menu configuration")
        public boolean isConfigurationValid() {
            return comboId == null ? variationId != null && expectedUnitPriceMinor != null
                    : variationId == null && expectedUnitPriceMinor == null && collectionId == null && selectedOptions.isEmpty();
        }
        public Line { selectedOptions = selectedOptions == null ? List.of() : List.copyOf(selectedOptions); }
        public Line(UUID variationId, int quantity, long expectedUnitPriceMinor) {
            this(variationId, quantity, expectedUnitPriceMinor, null, List.of());
        }
        public String configurationKey() {
            if (comboId != null) return "combo:" + comboId;
            return collectionId + ":" + variationId + ":" + selectedOptions.stream()
                    .sorted(Comparator.comparing(SelectedOption::optionId)).toList();
        }
    }
    public record SelectedOption(@NotNull UUID optionId, @Min(1) @Max(20) int quantity) {}
}
