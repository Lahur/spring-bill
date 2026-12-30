package hr.bill.spring_bill.dto.web.bill.draft;

import hr.bill.spring_bill.dto.web.bill.BillReviewResponse;
import hr.bill.spring_bill.model.enums.BillType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

@Builder
@Schema(description = "Response containing bill draft details for review")
public record BillDraftReviewResponse(

        @Schema(description = "Bill type determined from the client's OIB", example = "F2_BILL")
        BillType billType,

        @Schema(description = "Bill details; drafts have no profile and note, so those are null")
        BillReviewResponse review
) {
}
