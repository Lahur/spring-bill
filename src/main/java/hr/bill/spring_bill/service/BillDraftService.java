package hr.bill.spring_bill.service;

import hr.bill.spring_bill.dao.BillDraftRepository;
import hr.bill.spring_bill.dto.eposlovanje.enums.VatCategory;
import hr.bill.spring_bill.dto.web.bill.BillReviewResponse;
import hr.bill.spring_bill.dto.web.bill.draft.BillDraftItemDto;
import hr.bill.spring_bill.dto.web.bill.draft.BillDraftRequest;
import hr.bill.spring_bill.dto.web.bill.draft.BillDraftResponse;
import hr.bill.spring_bill.dto.web.bill.draft.BillDraftReviewResponse;
import hr.bill.spring_bill.exception.NotFoundException;
import hr.bill.spring_bill.mapper.BillDraftMapper;
import hr.bill.spring_bill.model.BillDraftEntity;
import hr.bill.spring_bill.model.BillDraftItemEntity;
import hr.bill.spring_bill.model.enums.BillType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class BillDraftService {

    private final BillDraftRepository billDraftRepository;

    private final BillDraftMapper billDraftMapper;

    private final BusinessEntityService businessEntityService;

    public List<BillDraftResponse> getAll() {
        return billDraftRepository.findAllByOrderByBillDateDescBillTimeDesc().stream()
                .map(this::toResponse).toList();
    }

    public BillDraftResponse getById(UUID id) {
        return billDraftRepository.findWithItemsById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new NotFoundException("Bill draft not found for id: " + id));
    }

    // Not @Transactional: the AMS check is a remote call, which shouldn't hold a database connection.
    public BillDraftResponse create(BillDraftRequest request) {
        BillType billType = determineBillType(request.clientOib(), Boolean.TRUE.equals(request.report()));
        log.info("Creating {} draft", billType);
        BillDraftEntity saved = billDraftRepository.save(billDraftMapper.toBillDraftEntity(request, billType));
        log.info("Created bill draft {}", saved.getId());
        return toResponse(saved);
    }

    /**
     * Deletes the draft a bill was just created from, if there was one. Never throws: the bill is already issued,
     * and an error would make the caller think it isn't.
     */
    public void deleteUsedDraft(UUID draftId) {
        if (draftId == null) {
            return;
        }
        try {
            billDraftRepository.deleteById(draftId);
            log.info("Deleted bill draft {}, its bill was created", draftId);
        } catch (RuntimeException e) {
            log.error("Bill was created, but its draft {} couldn't be deleted", draftId, e);
        }
    }

    /** Previews the draft without saving it. */
    public BillDraftReviewResponse review(BillDraftRequest request) {
        BillType billType = determineBillType(request.clientOib(), Boolean.TRUE.equals(request.report()));
        log.debug("Reviewing {} draft", billType);
        BillReviewResponse.BillReviewResponseBuilder review = BillReviewResponse.builder()
                .billNumber(request.fullBillId())
                .billDate(request.billDate())
                .billTime(request.billTime())
                .dueDate(request.dueDate())
                .orderNumber(request.orderNumber())
                .pdvType(request.vatCategory())
                .items(billDraftMapper.toBillItemRequests(request.items()))
                .buyerOib(request.clientOib())
                .buyerName(request.clientName())
                .buyerAddress(request.clientAddress())
                .buyerCity(request.clientCity())
                .buyerPostalZone(request.clientPostalCode());
        Amounts amounts = amounts(request.items().stream().map(BillDraftItemDto::baseAmount).toList(), request.vatCategory(), billType);
        review.baseAmount(amounts.base()).taxAmount(amounts.tax()).totalAmount(amounts.total());
        return BillDraftReviewResponse.builder().billType(billType).review(review.build()).build();
    }

    private BillDraftResponse toResponse(BillDraftEntity draft) {
        Amounts amounts = amounts(draft.getItems().stream().map(BillDraftItemEntity::getBaseAmount).toList(),
                draft.getVatCategory(), draft.getBillType());
        return billDraftMapper.toBillDraftResponse(draft, amounts.base(), amounts.tax(), amounts.total());
    }

    private record Amounts(BigDecimal base, BigDecimal tax, BigDecimal total) {
    }

    private static Amounts amounts(List<BigDecimal> itemAmounts, VatCategory vatCategory, BillType billType) {
        BigDecimal baseAmount = sum(itemAmounts);
        // Same rounding as the issued bills: per item on F1, on the sum on F2.
        BigDecimal taxAmount = billType == BillType.F1_BILL
                ? sum(itemAmounts.stream().map(amount -> tax(amount, vatCategory)).toList())
                : tax(baseAmount, vatCategory);
        return new Amounts(baseAmount, taxAmount, baseAmount.add(taxAmount));
    }

    private static BigDecimal sum(List<BigDecimal> amounts) {
        return amounts.stream().reduce(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), BigDecimal::add);
    }

    private static BigDecimal tax(BigDecimal amount, VatCategory vatCategory) {
        return amount.multiply(vatCategory.getRate()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    /** Clients published on AMS get an F2 bill; the others an F1 bill, unless the bill is only reported. */
    private BillType determineBillType(String clientOib, boolean report) {
        if (Boolean.TRUE.equals(businessEntityService.checkAmsByOib(clientOib).publishedOnAms())) {
            return BillType.F2_BILL;
        }
        return report ? BillType.F2_REPORT : BillType.F1_BILL;
    }
}
