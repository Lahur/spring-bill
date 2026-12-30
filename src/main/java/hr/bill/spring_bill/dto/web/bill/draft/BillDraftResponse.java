package hr.bill.spring_bill.dto.web.bill.draft;

import hr.bill.spring_bill.dto.eposlovanje.enums.VatCategory;
import hr.bill.spring_bill.model.enums.BillType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

@Builder
@Schema(description = "Bill draft")
public record BillDraftResponse(

        @Schema(description = "Id of the draft")
        UUID id,

        @Schema(description = "Bill type determined from the client's OIB", example = "F2_BILL")
        BillType billType,

        @Schema(description = "Clients OIB", example = "73660371074")
        String clientOib,

        @Schema(description = "Clients name", example = "PEVEX d.d.")
        String clientName,

        @Schema(description = "Clients address", example = "Savska cesta 84")
        String clientAddress,

        @Schema(description = "Clients city", example = "Sesvete")
        String clientCity,

        @Schema(description = "Clients postal code", example = "10360")
        String clientPostalCode,

        @Schema(description = "Full bill id", example = "140/1/1")
        String fullBillId,

        @Schema(description = "Order number this bill refers to", example = "indent P-1-100")
        String orderNumber,

        @Schema(description = "Type of VAT used on bill", enumAsRef = true, example = "Pdv25")
        VatCategory vatCategory,

        @Schema(description = "Date of the bill", example = "2026-06-26")
        LocalDate billDate,

        @Schema(description = "Time of the bill", example = "11:00:00")
        LocalTime billTime,

        @Schema(description = "Date until bill should be paid", example = "2026-07-15")
        LocalDate dueDate,

        @Schema(description = "Sum of the items without VAT", example = "100.00")
        BigDecimal baseAmount,

        @Schema(description = "VAT amount", example = "25.00")
        BigDecimal taxAmount,

        @Schema(description = "Amount with VAT", example = "125.00")
        BigDecimal totalAmount,

        @Schema(description = "Items (lines) of the bill")
        List<BillDraftItemDto> items
) {
}
