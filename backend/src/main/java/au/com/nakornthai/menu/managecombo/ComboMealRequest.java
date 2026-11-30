package au.com.nakornthai.menu.managecombo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;
import java.util.List;
import java.util.UUID;

public record ComboMealRequest(UUID id, @NotBlank @Size(max = 120) String name,
        @Size(max = 1000) String description, UUID imageId, @Positive @JsonDeserialize(using = IntegerMinorUnits.class) Long overridePriceMinor,
        boolean active, @Min(0) @Max(9999) int displayOrder, @PositiveOrZero Long version,
        @NotEmpty @Size(max = 30) List<@NotNull @Valid Component> components) {

    public record Component(@NotNull UUID variationId, @NotNull UUID collectionId,
            @Min(1) @Max(20) @JsonDeserialize(using = WholeQuantity.class) int quantity, @NotNull @Size(max = 100) List<@NotNull @Valid Option> options) {}
    public record Option(@NotNull UUID optionId, @Min(1) @Max(20) @JsonDeserialize(using = WholeQuantity.class) int quantity) {}

    public static final class IntegerMinorUnits extends ValueDeserializer<Long> {
        @Override public Long deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT))
                return (Long) context.handleUnexpectedToken(Long.class, parser);
            return parser.getLongValue();
        }
    }

    public static final class WholeQuantity extends ValueDeserializer<Integer> {
        @Override public Integer deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT))
                return (Integer) context.handleUnexpectedToken(Integer.class, parser);
            return parser.getIntValue();
        }
    }
}
