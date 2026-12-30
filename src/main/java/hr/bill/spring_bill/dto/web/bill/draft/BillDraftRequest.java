package hr.bill.spring_bill.dto.web.bill.draft;

import hr.bill.spring_bill.dto.eposlovanje.enums.VatCategory;
import hr.bill.spring_bill.validation.ValidOib;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Builder
@Schema(description = "Request for creation of a bill draft; the bill type is determined from the client's OIB")
public record BillDraftRequest(

        @Schema(description = "Clients OIB", example = "73660371074")
        @NotNull(message = "Client OIB can't be null")
        @ValidOib
        String clientOib,

        @Schema(description = "Whether the bill is only reported (F2 report). Ignored for clients published on AMS, who always get an F2 bill",
                example = "false")
        Boolean report,

        @Schema(description = "Clients name", example = "PEVEX d.d.")
        @NotBlank(message = "Client name can't be blank")
        @Size(max = 255, message = "Client name is too long")
        String clientName,

        @Schema(description = "Clients address", example = "Savska cesta 84")
        @NotBlank(message = "Client address can't be blank")
        @Size(max = 255, message = "Client address is too long")
        String clientAddress,

        @Schema(description = "Clients city", example = "Sesvete")
        @NotBlank(message = "Client city can't be blank")
        @Size(max = 255, message = "Client city is too long")
        String clientCity,

        @Schema(description = "Clients postal code", example = "10360")
        @NotBlank(message = "Client postal code can't be blank")
        @Size(max = 20, message = "Client postal code is too long")
        String clientPostalCode,

        @Schema(description = "Full bill id", example = "140/1/1")
        @NotBlank(message = "Full bill id can't be blank")
        @Size(max = 255, message = "Full bill id is too long")
        String fullBillId,

        @Schema(description = "Order number this bill refers to", example = "indent P-1-100")
        @Size(max = 255, message = "Order number is too long")
        String orderNumber,

        @Schema(description = "Type of VAT used on bill", enumAsRef = true, example = "Pdv25")
        @NotNull(message = "Vat category can't be null")
        VatCategory vatCategory,

        @Schema(description = "Date of the bill", example = "2026-06-26")
        @NotNull(message = "Bill date can't be null")
        LocalDate billDate,

        @Schema(description = "Time of the bill", example = "11:00:00")
        @NotNull(message = "Bill time can't be null")
        LocalTime billTime,

        @Schema(description = "Date until bill should be paid", example = "2026-07-15")
        @NotNull(message = "Due date can't be null")
        LocalDate dueDate,

        @Schema(description = "Items (lines) of the bill")
        @NotEmpty(message = "Bill draft must have at least one item")
        List<@Valid @NotNull BillDraftItemDto> items
) {
}
