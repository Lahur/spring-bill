package hr.bill.spring_bill.dto.web.dashboard;

import hr.bill.spring_bill.model.enums.BillDocumentStatus;
import hr.bill.spring_bill.model.enums.BillType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.time.Instant;
import java.util.UUID;

@Schema(description = "A recent status change of a stored bill")
@Builder
public record BillStatusChangeResponse(

        @Schema(description = "Status change id")
        UUID id,

        @Schema(description = "Id of the bill in the remote system", example = "12345")
        Long systemId,

        @Schema(description = "Bill number", example = "140/1/1")
        String fullBillId,

        @Schema(description = "Client name, N/A for changes recorded before it was tracked", example = "Client d.o.o.")
        String clientName,

        @Schema(description = "Bill type", example = "F2_BILL")
        BillType billType,

        @Schema(description = "Status before the change, null if the bill had none", example = "NaSlanju")
        BillDocumentStatus oldStatus,

        @Schema(description = "Status after the change, null if it was cleared", example = "Isporucen")
        BillDocumentStatus newStatus,

        @Schema(description = "When the change was recorded", example = "2026-12-29T00:30:00Z")
        Instant changedAt
) {
}
