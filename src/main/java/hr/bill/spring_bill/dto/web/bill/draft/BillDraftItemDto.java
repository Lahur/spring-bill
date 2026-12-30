package hr.bill.spring_bill.dto.web.bill.draft;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.math.BigDecimal;

@Builder
@Schema(description = "Single item (line) of a bill draft")
public record BillDraftItemDto(

        @Schema(description = "Base amount for bill item", example = "1000.44")
        @NotNull(message = "Base amount can't be null")
        @Positive(message = "Base amount must be positive")
        @Digits(integer = 17, fraction = 2, message = "Base amount can have at most 17 digits and 2 decimals")
        BigDecimal baseAmount,

        @Schema(description = "Name of the bill item", example = "Parking lot")
        @NotBlank(message = "Bill item name can't be blank")
        @Size(max = 255, message = "Bill item name is too long")
        String billItemName,

        @Schema(description = "Description of bill item", example = "Parking lot for Pevex")
        @NotBlank(message = "Bill item description can't be blank")
        @Size(max = 500, message = "Bill item description is too long")
        String billItemDescription
) {
}
