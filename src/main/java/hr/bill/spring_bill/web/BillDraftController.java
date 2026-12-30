package hr.bill.spring_bill.web;

import hr.bill.spring_bill.dto.web.bill.draft.BillDraftRequest;
import hr.bill.spring_bill.dto.web.bill.draft.BillDraftResponse;
import hr.bill.spring_bill.dto.web.bill.draft.BillDraftReviewResponse;
import hr.bill.spring_bill.service.BillDraftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/bill/draft")
@PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
@RequiredArgsConstructor
@Tag(name = "Bill Draft", description = "Endpoints for managing bill drafts")
public class BillDraftController {

    private final BillDraftService billDraftService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'ADMINISTRATION', 'MANAGER')")
    @Operation(summary = "Get all bill drafts", description = "Newest bill date first")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bill drafts retrieved successfully"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public List<BillDraftResponse> getAll() {
        return billDraftService.getAll();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'ADMINISTRATION', 'MANAGER')")
    @Operation(summary = "Get a bill draft by ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bill draft retrieved successfully"),
            @ApiResponse(responseCode = "404", description = "Bill draft not found"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public BillDraftResponse getById(@PathVariable UUID id) {
        return billDraftService.getById(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a new bill draft", description = "The bill type is determined by checking the client's OIB on AMS")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Bill draft created successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid request body"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public BillDraftResponse create(@RequestBody @Validated BillDraftRequest request) {
        return billDraftService.create(request);
    }

    @PostMapping("/review")
    @Operation(summary = "Preview a bill draft before creating it")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bill draft preview generated successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid request body"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public BillDraftReviewResponse review(@RequestBody @Validated BillDraftRequest request) {
        return billDraftService.review(request);
    }
}
