package hr.bill.spring_bill.web;

import hr.bill.spring_bill.dto.web.bill.BillResponse;
import hr.bill.spring_bill.dto.web.bill.BillReviewResponse;
import hr.bill.spring_bill.dto.web.bill.BillSearchParams;
import hr.bill.spring_bill.dto.web.bill.b2b.ReportBillRequest;
import hr.bill.spring_bill.dto.web.bill.info.BillInfoResponse;
import hr.bill.spring_bill.service.BillDraftService;
import hr.bill.spring_bill.service.document.F2ReportStrategy;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/bill/f2-report")
@PreAuthorize("hasAnyRole('ADMIN', 'ADMINISTRATION')")
@RequiredArgsConstructor
@Tag(name = "F2 Report Bill", description = "Endpoints for managing F2 report bills")
public class F2ReportBillController {

    private final F2ReportStrategy f2ReportStrategy;

    private final BillDraftService billDraftService;

    @GetMapping
    @Operation(summary = "Get all bills")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bills retrieved successfully"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public List<BillResponse> getBills() {
        return f2ReportStrategy.getBills();
    }

    @PostMapping("/filter")
    @Operation(summary = "Get bills filtered by date range")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bills retrieved successfully"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public List<BillResponse> getBillsFilter(@RequestBody @Validated BillSearchParams params) {
        return f2ReportStrategy.getBillsFilter(params);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Create a new bill", description = "Accepts the bill request alongside an optional order document to attach to the invoice")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bill created successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid request body"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public BillResponse createBill(
            @RequestPart("request") @Validated ReportBillRequest request,
            @Parameter(description = "Order document to attach alongside the generated invoice PDF")
            @RequestPart(value = "orderDocument", required = false) MultipartFile orderDocument) {
        if (orderDocument != null && !orderDocument.isEmpty()) {
            if (request.getOrderNumber() == null || request.getOrderNumber().isBlank()) {
                throw new IllegalArgumentException("orderNumber is required when orderDocument is provided");
            }
            try {
                request.setOrderDocumentBytes(orderDocument.getBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            request.setOrderDocumentFilename(request.getOrderNumber() + ".pdf");
        }
        BillResponse bill = f2ReportStrategy.createBill(request);
        billDraftService.deleteUsedDraft(request.getDraftId());
        return bill;
    }

    @PostMapping("/full-refresh")
    @Operation(summary = "Fully refresh bills for the current month",
            description = "F2 report bills have no upstream source, so this is a no-op that always returns 0. Returns the number of bills synced")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bills refreshed successfully"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public int fullRefresh() {
        return f2ReportStrategy.fullRefresh();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get bill details by ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bill details retrieved successfully"),
            @ApiResponse(responseCode = "404", description = "Bill not found"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public BillInfoResponse getBillInfo(@Parameter(description = "Bill ID") @PathVariable UUID id) {
        return f2ReportStrategy.getBillInfo(id.toString());
    }

    @PostMapping("/cancel")
    @Operation(summary = "Cancels a bill")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bill cancelled successfully"),
            @ApiResponse(responseCode = "404", description = "Bill not found"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public BillResponse cancelBill(
            @Parameter(description = "ID of the bill to cancel") @RequestParam Long originalId,
            @Parameter(description = "ID of the new cancellation document") @RequestParam Integer newId) {
        return f2ReportStrategy.cancel(originalId.toString(), newId.toString());
    }

    @PostMapping("/review")
    @Operation(summary = "Preview a bill before creating it")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bill preview generated successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid request body"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public BillReviewResponse reviewBill(@RequestBody @Validated ReportBillRequest request) {
        return f2ReportStrategy.reviewBill(request);
    }

}