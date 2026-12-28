package hr.bill.spring_bill.service.document;

import hr.bill.spring_bill.dto.web.bill.BillItemRequest;
import feign.FeignException;
import hr.bill.spring_bill.service.HubBillRenderer;
import hr.bill.spring_bill.dto.bill_pdf.common.HubAssetUrls;
import hr.bill.spring_bill.model.enums.HubAssetType;
import hr.bill.spring_bill.service.TenantHubAssetService;
import hr.bill.spring_bill.clients.eposlovanje.EposlovanjeClient;
import hr.bill.spring_bill.clients.eposlovanje.params.DocumentListParams;
import hr.bill.spring_bill.clients.eposlovanje_util.EposlovanjeUtilClient;
import hr.bill.spring_bill.model.TenantEntity;
import hr.bill.spring_bill.service.TenantService;
import hr.bill.spring_bill.dao.BillRepository;
import hr.bill.spring_bill.dto.bill_pdf.common.BillPdfItemDto;
import hr.bill.spring_bill.dto.bill_pdf.common.InvoiceLineDto;
import hr.bill.spring_bill.dto.bill_pdf.common.MonetaryTotalDto;
import hr.bill.spring_bill.dto.bill_pdf.common.TaxSubtotalDto;
import hr.bill.spring_bill.dto.bill_pdf.request.BillRequest;
import hr.bill.spring_bill.dto.bill_pdf.request.BillWithDetailsRequest;
import hr.bill.spring_bill.dto.eposlovanje.enums.PaymentMeans;
import hr.bill.spring_bill.dto.eposlovanje.enums.VatCategory;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.common.DocumentStatus;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.request.DocumentSendRequest;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.response.DocumentGetResponse;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.response.DocumentStatusResponse;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje_util.common.PaymentParty;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje_util.response.ApiResponse;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje_util.response.BusinessEntity;
import hr.bill.spring_bill.dto.web.BillReportType;
import hr.bill.spring_bill.dto.web.BusinessCheckResponse;
import hr.bill.spring_bill.dto.web.bill.BaseBillRequest;
import hr.bill.spring_bill.dto.web.bill.BillResponse;
import hr.bill.spring_bill.dto.web.bill.BillReviewResponse;
import hr.bill.spring_bill.dto.web.bill.BillSearchParams;
import hr.bill.spring_bill.dto.web.bill.b2b.F2BillRequest;
import hr.bill.spring_bill.dto.web.bill.info.BillInfoResponse;
import hr.bill.spring_bill.mapper.*;
import hr.bill.spring_bill.model.BankTransactionEntity;
import hr.bill.spring_bill.model.BillEntity;
import hr.bill.spring_bill.model.enums.BillDocumentStatus;
import hr.bill.spring_bill.model.enums.BillType;
import hr.bill.spring_bill.model.enums.CreditDebitIndicator;
import hr.bill.spring_bill.service.*;
import hr.bill.spring_bill.xml.ubl.model.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class F2OutgoingStrategy implements BillStrategy {

    private static final String CUSTOMIZATION_ID =
            "urn:cen.eu:en16931:2017#compliant#urn:mfin.gov.hr:cius-2025:1.0#conformant#urn:mfin.gov.hr:ext-2025:1.0";

    private final EposlovanjeClient eposlovanjeClient;

    private final EposlovanjeUtilClient eposlovanjeUtilClient;

    private final HubBillRenderer hubBillRenderer;

    private final TenantHubAssetService tenantHubAssetService;

    private final UblXmlService ublXmlService;
    
    private final BusinessEntityService businessEntityService;

    private final TenantService tenantService;

    @Value("${bill.schedule.sync-lookback-weeks}")
    private long syncLookbackWeeks;

    @Value("${bill.eposlovanje.post-send-delay-ms:2000}")
    private long postSendDelayMs;

    private final PaymentInfoMapper paymentInfoMapper;

    private final UblInvoiceMapper ublInvoiceMapper;

    private final BillEntityMapper billEntityMapper;

    private final BillInfoMapper billInfoMapper;

    private final PaymentReferenceMatcher paymentReferenceMatcher;

    private final BillCancellationLinker billCancellationLinker;

    private final BillRepository repository;

    private final BankStatementPaymentSync bankStatementPaymentSync;

    @Override
    public BillReportType getType() {
        return BillReportType.F2_OUTGOING;
    }

    @Override
    public List<BillResponse> getBills() {
        List<BillEntity> bills = repository.findAllByBillTypeOrderByBillDateDesc(BillType.F2_BILL);
        return billCancellationLinker.link(billEntityMapper.toBillResponseList(bills), BillType.F2_BILL);
    }

    @Override
    public List<BillResponse> getBillsFilter(BillSearchParams params) {
        DocumentListParams.DocumentListParamsBuilder queryBuilder = DocumentListParams.builder();
        if (params.dateFrom() != null) {
            queryBuilder.issuedFrom(params.dateFrom().atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME));
        }
        if (params.dateTill() != null) {
            queryBuilder.issuedTo(params.dateTill().plusDays(1).atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME));
        }
        List<BillResponse> bills = eposlovanjeClient.getOutgoingDocuments(queryBuilder.build()).stream()
                .map(dsr -> billEntityMapper.toBillResponse(dsr, BillType.F2_BILL))
                .toList();
        return billCancellationLinker.link(
                readMissingCancellations(paymentReferenceMatcher.markPaidByBillSystemId(bills)), BillType.F2_BILL);
    }

    /**
     * Older bills are periodically deleted locally, and their storno links with them. Sets {@code cancelsBillId}
     * on negative bills that aren't stored locally by reading it from their XML.
     */
    private List<BillResponse> readMissingCancellations(List<BillResponse> bills) {
        List<Long> negativeIds = bills.stream()
                .filter(bill -> bill.totalAmount().signum() < 0)
                .map(BillResponse::systemId)
                .toList();
        if (negativeIds.isEmpty()) {
            return bills;
        }
        Set<Long> missingIds = new HashSet<>(negativeIds);
        repository.findAllByBillTypeAndSystemIdIn(BillType.F2_BILL, negativeIds)
                .forEach(stored -> missingIds.remove(stored.getSystemId()));
        return bills.stream()
                .map(bill -> missingIds.contains(bill.systemId())
                        ? bill.toBuilder().cancelsBillId(fetchCancelledBillId(bill.systemId())).build()
                        : bill)
                .toList();
    }

    private String fetchCancelledBillId(Long systemId) {
        try {
            return BillCancellationLinker.cancelledBillId(
                    ublXmlService.parse(eposlovanjeClient.getDocument(systemId).document()));
        } catch (RuntimeException e) {
            // The link is only a detail of the list, so one unreadable document must not fail all of it.
            log.warn("Could not read which bill F2 outgoing bill {} cancels", systemId, e);
            return null;
        }
    }

    @Override
    public PaidUnpaidTotals getMonthlyTotals(LocalDate monthStart) {
        TenantEntity tenant = tenantService.get();
        log.debug("Computing F2 outgoing monthly totals for {}", monthStart);
        DocumentListParams params = DocumentListParams.builder()
                .issuedFrom(monthStart.atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME))
                .issuedTo(monthStart.plusMonths(1).atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME))
                .build();
        List<DocumentStatusResponse> documents = eposlovanjeClient.getOutgoingDocuments(params);
        Set<String> paidReferences = paymentReferenceMatcher.paidReferences(CreditDebitIndicator.CRDT, tenant.getIban());
        Set<String> paidBillSystemIds = paymentReferenceMatcher.paidBillSystemIds(documents.stream()
                .map(d -> String.valueOf(d.id()))
                .toList());
        BigDecimal paid = BigDecimal.ZERO;
        BigDecimal unpaid = BigDecimal.ZERO;
        for (DocumentStatusResponse d : documents) {
            BigDecimal amount = BigDecimal.valueOf(d.amount());
            if (d.status() == DocumentStatus.PlacenUPotpunosti
                    || paidBillSystemIds.contains(String.valueOf(d.id()))
                    || paymentReferenceMatcher.isPaid(paidReferences, d.documentId())) {
                paid = paid.add(amount);
            } else {
                unpaid = unpaid.add(amount);
            }
        }
        return new PaidUnpaidTotals(paid, unpaid);
    }

    @Override
    public Optional<LocalDate> findEarliestBillMonth() {
        return eposlovanjeClient.getOutgoingDocuments(DocumentListParams.builder().build()).stream()
                .map(d -> LocalDateTime.parse(d.issuedOn()))
                .min(LocalDateTime::compareTo)
                .map(dt -> dt.toLocalDate().withDayOfMonth(1));
    }

    @Override
    public BillDocument createDocument(String id) {
        TenantEntity tenant = tenantService.get();
        log.debug("Creating document for F2 outgoing bill {}", id);
        DocumentGetResponse documentResponse = eposlovanjeClient.getDocument(Long.parseLong(id));
        UblInvoice ublInvoice = ublXmlService.parse(documentResponse.document());
        ApiResponse apiResponse = eposlovanjeUtilClient.generatePdf417(paymentInfoMapper.toPaymentInfo(tenant, ublInvoice));
        HubAssetUrls assets = tenantHubAssetService.assetUrls(
                HubAssetType.OUTGOING_BILL, HubAssetType.OUTGOING_BILL_INFO, HubAssetType.LOGO);
        BillWithDetailsRequest billWithDetailsRequest = ublInvoiceMapper.toBillWithDetailsRequest(
                ublInvoice, apiResponse.message(), assets);
        return BillDocument.builder()
                .content(hubBillRenderer.renderBillWithDetails(billWithDetailsRequest))
                .filename(ublInvoice.getId().replace("/", "-").replace("\\", "-"))
                .build();
    }

    @Override
    public BillResponse createBill(BaseBillRequest request) {
        if (request instanceof F2BillRequest f2BillRequest) {
                log.info("Creating F2 outgoing bill {} for buyer OIB {}", f2BillRequest.getBillId(), f2BillRequest.getBuyerOib());
                BusinessCheckResponse businessCheckResponse = businessEntityService.checkByOib(f2BillRequest.getBuyerOib());
                if(!businessCheckResponse.amsCheckResponse().publishedOnAms()) {
                    throw new IllegalArgumentException("Business entity failed AMS check");
                }
                UblInvoice invoice = toUblInvoice(f2BillRequest, Optional.ofNullable(businessCheckResponse.businessEntity()));
                String xmlRequest = ublXmlService.generateXml(invoice);
                DocumentSendRequest documentSendRequest = DocumentSendRequest.builder()
                        .document(xmlRequest)
                        .softwareId("TEHNOMODUS_SPRING_APP")
                        .sendAsEmail(false)
                        .build();
                try {
                    eposlovanjeClient.sendDocument(documentSendRequest);
                }
                catch (FeignException.FeignClientException e) {
                    throw e;
                }
                try {
                    Thread.sleep(postSendDelayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(e);
                }
                List<DocumentStatusResponse> bills = eposlovanjeClient.getOutgoingDocuments(DocumentListParams.builder()
                        .issuedFrom(f2BillRequest.getBillDate().atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME))
                        .issuedTo(LocalDate.now(CroatianTimeZone.ZONE).plusDays(1).atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME))
                        .build());
                DocumentStatusResponse lastBill = bills.stream()
                        .filter(b -> b.documentId().equals(String.format("%d/1/1", f2BillRequest.getBillId())))
                        .findAny().get();
                BillEntity billEntity = billEntityMapper.toBillEntity(lastBill, BillType.F2_BILL);
                billEntity.setPaymentReference(HrPaymentReferenceService.fullReference(invoice.getPaymentMeans().getPaymentId()));
                billEntity = repository.save(billEntity);
                log.info("Created F2 outgoing bill {}", billEntity.getFullBillId());
                return billEntityMapper.toBillResponse(billEntity);
        }
        return null;
    }

    @Override
    public BillInfoResponse getBillInfo(String id) {
        log.debug("Fetching bill info for F2 outgoing bill {}", id);
        DocumentGetResponse documentResponse = eposlovanjeClient.getDocument(Long.parseLong(id));
        UblInvoice ublInvoice = ublXmlService.parse(documentResponse.document());
        return billInfoMapper.toBillInfoResponse(ublInvoice);
    }

    @Override
    public BillResponse cancel(String originalId, String newId) {
        log.info("Cancelling F2 outgoing bill {} with replacement {}", originalId, newId);
        long parsedOriginalId = Long.parseLong(originalId);
        int parsedNewId = Integer.parseInt(newId);
        DocumentGetResponse response = eposlovanjeClient.getDocument(parsedOriginalId);
        UblInvoice orig = ublXmlService.parse(response.document());
        UblInvoice cancellation = toCancellationUblInvoice(orig, parsedNewId);
        String xml = ublXmlService.generateXml(cancellation);
        DocumentSendRequest documentSendRequest = DocumentSendRequest.builder()
                .document(xml)
                .softwareId("TEHNOMODUS_SPRING_APP")
                .sendAsEmail(false)
                .build();
        eposlovanjeClient.sendDocument(documentSendRequest);
        try {
            Thread.sleep(postSendDelayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
        LocalDate billDate = LocalDate.parse(orig.getIssueDate());
        List<DocumentStatusResponse> bills = eposlovanjeClient.getOutgoingDocuments(DocumentListParams.builder()
                .issuedFrom(billDate.atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME))
                .issuedTo(billDate.plusDays(1).atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME))
                .build());
        DocumentStatusResponse lastBill = bills.stream()
                .filter(b -> b.documentId().equals(String.format("%d/1/1", parsedNewId)))
                .findAny().get();
        BillEntity billEntity = billEntityMapper.toBillEntity(lastBill, BillType.F2_BILL);
        billEntity.setCancelledBillFullId(orig.getId());
        if (cancellation.getPaymentMeans() != null) {
            billEntity.setPaymentReference(HrPaymentReferenceService.fullReference(cancellation.getPaymentMeans().getPaymentId()));
        }
        billEntity = repository.save(billEntity);
        return billEntityMapper.toBillResponse(billEntity);
    }

    @Override
    public BillReviewResponse reviewBill(BaseBillRequest request) {
        if (request instanceof F2BillRequest f2BillRequest) {
            log.debug("Reviewing F2 outgoing bill request for buyer OIB {}", f2BillRequest.getBuyerOib());
            BillReviewResponse.BillReviewResponseBuilder builder = BillReviewResponse.builder()
                    .billNumber(String.format("%d/1/1", f2BillRequest.getBillId()))
                    .billDate(f2BillRequest.getBillDate())
                    .billTime(f2BillRequest.getBillTime())
                    .dueDate(f2BillRequest.getDueDate())
                    .items(f2BillRequest.getItems())
                    .pdvType(f2BillRequest.getVatCategory())
                    .profile(f2BillRequest.getProfile())
                    .orderNumber(f2BillRequest.getOrderNumber())
                    .note(f2BillRequest.getNote());
            businessEntityService.findByOib(f2BillRequest.getBuyerOib()).ifPresentOrElse(
                    be -> builder.buyerOib(be.oib())
                            .buyerName(be.name())
                            .buyerAddress(be.headquatersAddress())
                            .buyerCity(be.headquatersCity())
                            .buyerPostalZone(be.headquatersZip()),
                    () -> builder.buyerOib(f2BillRequest.getBuyerOib())
                            .buyerName(f2BillRequest.getBuyerName())
                            .buyerAddress(f2BillRequest.getBuyerAddress())
                            .buyerCity(f2BillRequest.getBuyerCity())
                            .buyerPostalZone(f2BillRequest.getBuyerPostalCode())
            );
            ComputedAmounts computedAmounts = computeAmounts(f2BillRequest, Boolean.FALSE);
            builder.baseAmount(new BigDecimal(computedAmounts.monetaryTotal().taxExclusiveAmount()))
                    .taxAmount(new BigDecimal(computedAmounts.taxTotalAmount()))
                    .totalAmount(new BigDecimal(computedAmounts.monetaryTotal().taxInclusiveAmount()));
            return builder.build();
        }
        return null;
    }

    @Override
    public void sync() {
        log.debug("Syncing F2 outgoing bills");
        DocumentListParams.DocumentListParamsBuilder builder =DocumentListParams.builder();
        repository.findFirstByBillTypeOrderByBillDateDesc(BillType.F2_BILL).ifPresentOrElse((b) -> {
            builder.issuedFrom(b.getBillDate().plusMinutes(10).format(DateTimeFormatter.ISO_DATE_TIME));
        }, () -> {
            builder.issuedFrom(LocalDate.now(CroatianTimeZone.ZONE).withDayOfMonth(1).minusWeeks(syncLookbackWeeks).atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME));
        });

        // Documents newly issued since the last sync cursor, plus any document whose status changed
        // since yesterday's midnight - the latter may have been issued before the cursor and would otherwise
        // be missed. The sync runs shortly after midnight, so today alone would miss nearly all changes.
        int synced = syncDocuments(builder.build(), LocalDate.now(CroatianTimeZone.ZONE).minusDays(1));
        log.info("Synced {} F2 outgoing bill(s)", synced);
    }

    @Override
    public int fullRefresh() {
        log.debug("Fully refreshing F2 outgoing bills for the current month");
        LocalDate monthStart = LocalDate.now(CroatianTimeZone.ZONE).withDayOfMonth(1);
        int synced = syncDocuments(DocumentListParams.builder()
                .issuedFrom(monthStart.atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME))
                .build(), monthStart);
        bankStatementPaymentSync.sync(this, BillType.F2_BILL, monthStart);
        log.info("Fully refreshed {} F2 outgoing bill(s) since {}", synced, monthStart);
        return synced;
    }

    private int syncDocuments(DocumentListParams issuedParams, LocalDate modifiedFrom) {
        Map<Long, DocumentStatusResponse> documents = new LinkedHashMap<>();
        eposlovanjeClient.getOutgoingDocuments(issuedParams).forEach(d -> documents.put(d.id(), d));
        eposlovanjeClient.getOutgoingDocuments(DocumentListParams.builder()
                        .modifiedFrom(modifiedFrom.atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME))
                        .build())
                .forEach(d -> documents.put(d.id(), d));

        List<BillEntity> billEntities = documents.values().stream()
                .map(this::toSyncedBillEntity)
                .toList();
        logDuplicateSystemIds(billEntities);
        repository.saveAll(billEntities);
        return billEntities.size();
    }

    private BillEntity toSyncedBillEntity(DocumentStatusResponse dsr) {
        BillEntity mapped = billEntityMapper.toBillEntity(dsr, BillType.F2_BILL);
        return repository.findBySystemIdAndBillType(dsr.id(), BillType.F2_BILL)
                .map(existing -> {
                    if (existing.getDocumentStatus() != BillDocumentStatus.PlacenUPotpunosti) {
                        existing.setDocumentStatus(mapped.getDocumentStatus());
                    }
                    existing.setTotalAmount(mapped.getTotalAmount());
                    existing.setClientName(mapped.getClientName());
                    existing.setClientOib(mapped.getClientOib());
                    existing.setFullBillId(mapped.getFullBillId());
                    existing.setBillDate(mapped.getBillDate());
                    return existing;
                })
                .orElseGet(() -> {
                    UblInvoice invoice = ublXmlService.parse(eposlovanjeClient.getDocument(dsr.id()).document());
                    mapped.setPaymentReference(paymentReference(invoice));
                    mapped.setCancelledBillFullId(BillCancellationLinker.cancelledBillId(invoice));
                    return mapped;
                });
    }

    private static String paymentReference(UblInvoice invoice) {
        String paymentId = invoice.getPaymentMeans() != null ? invoice.getPaymentMeans().getPaymentId() : null;
        return paymentId == null ? null : HrPaymentReferenceService.fullReference(paymentId);
    }

    private void logDuplicateSystemIds(List<BillEntity> billEntities) {
        billEntities.stream()
                .collect(Collectors.groupingBy(BillEntity::getSystemId))
                .forEach((systemId, duplicates) -> {
                    if (duplicates.size() > 1) {
                        log.warn("Duplicate systemId {} found in {} bills: {}", systemId, duplicates.size(),
                                duplicates.stream().map(BillEntity::getFullBillId).toList());
                    }
                });
    }

    @Override
    public void deleteAll() {
        log.debug("Deleting all F2 outgoing bills");
        repository.deleteAllByBillType(BillType.F2_BILL);
    }

    @Override
    public void incrementSentCount(String id) {
        log.debug("Incrementing sent count for F2 outgoing bill {}", id);
        // The bill may have been sent straight from the remote system without being synced locally
        repository.findBySystemIdAndBillType(Long.parseLong(id), BillType.F2_BILL)
                .ifPresentOrElse(billEntity -> {
                    billEntity.setSentCount(billEntity.getSentCount() + 1);
                    repository.save(billEntity);
                }, () -> log.debug("F2 outgoing bill {} not stored locally, skipping sent count increment", id));
    }

    @Override
    public int markPaidFromBankStatement(List<BankTransactionEntity> transactions) {
        TenantEntity tenant = tenantService.get();
        List<BillEntity> candidates = repository.findAllByBillTypeOrderByBillDateDesc(BillType.F2_BILL);
        int updated = 0;
        for (BankTransactionEntity tx : transactions) {
            if (tx.getCreditDebitIndicator() != CreditDebitIndicator.CRDT) continue;
            if (!tenant.getIban().equalsIgnoreCase(tx.getReceiverIban())) continue;
            for (BillEntity bill : candidates) {
                if (HrPaymentReferenceService.matches(tx.getReference(), expectedReference(bill))) {
                    bill.setDocumentStatus(BillDocumentStatus.PlacenUPotpunosti);
                    repository.save(bill);
                    tx.setBillSystemId(billSystemId(bill));
                    updated++;
                    break;
                }
            }
        }
        log.info("Marked {} F2 outgoing bill(s) as paid from bank statement", updated);
        return updated;
    }

    @Override
    public RemoteMatchResult matchBillSystemIdsFromRemote(List<BankTransactionEntity> unresolvedTransactions, LocalDate from, LocalDate to) {
        TenantEntity tenant = tenantService.get();
        List<BankTransactionEntity> candidates = unresolvedTransactions.stream()
                .filter(tx -> tx.getCreditDebitIndicator() == CreditDebitIndicator.CRDT)
                .filter(tx -> tenant.getIban().equalsIgnoreCase(tx.getReceiverIban()))
                .toList();
        if (candidates.isEmpty()) {
            return RemoteMatchResult.empty();
        }
        DocumentListParams.DocumentListParamsBuilder window = DocumentListParams.builder();
        if (from != null) {
            window.issuedFrom(from.atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME));
        }
        if (to != null) {
            window.issuedTo(to.plusDays(1).atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME));
        }
        List<DocumentStatusResponse> unpaid = eposlovanjeClient.getOutgoingDocuments(window.build()).stream()
                .filter(d -> d.status() != DocumentStatus.PlacenUPotpunosti)
                .toList();
        int updated = 0;
        Set<LocalDate> updatedMonths = new HashSet<>();
        for (BankTransactionEntity tx : candidates) {
            for (DocumentStatusResponse document : unpaid) {
                if (HrPaymentReferenceService.referencesMatch(tx.getReference(), document.documentId())) {
                    tx.setBillSystemId(String.valueOf(document.id()));
                    markLocalBillPaid(document.id());
                    updatedMonths.add(LocalDateTime.parse(document.issuedOn()).toLocalDate().withDayOfMonth(1));
                    updated++;
                    break;
                }
            }
        }
        log.info("Resolved {} bank transaction(s) against upstream unpaid F2 outgoing bills", updated);
        return new RemoteMatchResult(updated, updatedMonths);
    }

    private void markLocalBillPaid(Long systemId) {
        repository.findBySystemIdAndBillType(systemId, BillType.F2_BILL).ifPresent(bill -> {
            bill.setDocumentStatus(BillDocumentStatus.PlacenUPotpunosti);
            repository.save(bill);
        });
    }

    private String expectedReference(BillEntity bill) {
        return bill.getPaymentReference() != null
                ? bill.getPaymentReference()
                : HrPaymentReferenceService.buildReference(bill.getFullBillId());
    }

    private ComputedAmounts computeAmounts(F2BillRequest request, Boolean negative) {
        int quantity = negative ? -1 : 1;
        VatCategory vatCat = request.getVatCategory();
        BigDecimal qty = BigDecimal.valueOf(quantity);
        List<InvoiceLineDto> lines = new ArrayList<>();
        BigDecimal lineExt = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        for (BillItemRequest item : request.getItems()) {
            BigDecimal itemLineExt = item.baseAmount().multiply(qty).setScale(2, RoundingMode.HALF_UP);
            // BT-146 (Item net price) must never be negative per EN16931 BR-27. For a storno the
            // sign is carried by the invoiced quantity (-1) and the line extension amount, not the price.
            BigDecimal unitPrice = item.baseAmount().abs().setScale(2, RoundingMode.HALF_UP);
            lines.add(new InvoiceLineDto(
                    lines.size() + 1,
                    item.billItemName(),
                    item.billItemDescription(),
                    "71.12.20",
                    String.valueOf(quantity),
                    "H87",
                    unitPrice.toPlainString(),
                    itemLineExt.toPlainString(),
                    vatCat.getId()
            ));
            lineExt = lineExt.add(itemLineExt);
        }
        BigDecimal taxAmount = lineExt.multiply(vatCat.getRate())
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal taxInclusive = lineExt.add(taxAmount);

        TaxSubtotalDto subtotal = new TaxSubtotalDto(
                vatCat.getId(),
                fmtRate(vatCat.getRate()),
                lineExt.toPlainString(),
                taxAmount.toPlainString(),
                vatCat.getTaxExemptionReason()
        );

        MonetaryTotalDto monetaryTotal = new MonetaryTotalDto(
                lineExt.toPlainString(),
                lineExt.toPlainString(),
                taxInclusive.toPlainString(),
                "0.00",
                taxInclusive.toPlainString()
        );

        return new ComputedAmounts(
                "EUR",
                String.format("HR00 %d-1-1", request.getBillId()),
                taxAmount.toPlainString(),
                List.of(subtotal),
                lines,
                monetaryTotal
        );
    }

    private record ComputedAmounts(
            String cur,
            String paymentId,
            String taxTotalAmount,
            List<TaxSubtotalDto> taxSubtotals,
            List<InvoiceLineDto> lines,
            MonetaryTotalDto monetaryTotal
    ) {}

    private UblInvoice toUblInvoice(F2BillRequest request, Optional<BusinessEntity> businessEntity) {
        TenantEntity tenant = tenantService.get();
        DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        DateTimeFormatter timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss");
        ComputedAmounts computed = computeAmounts(request, Boolean.FALSE);
        String buyerOib = businessEntity.map(BusinessEntity::oib).orElse(request.getBuyerOib());
        String buyerName = businessEntity.map(BusinessEntity::name).orElse(request.getBuyerName());
        String buyerStreet = businessEntity.map(BusinessEntity::headquatersAddress).orElse(request.getBuyerAddress());
        String buyerCity = businessEntity.map(BusinessEntity::headquatersCity).orElse(request.getBuyerCity());
        String buyerPostalZone = businessEntity.map(BusinessEntity::headquatersZip).orElse(request.getBuyerPostalCode());
        return UblInvoice.builder()
                .ublExtensions(UblExtensions.empty())
                .customizationId(CUSTOMIZATION_ID)
                .profileId(request.getProfile().name())
                .id(String.format("%d/1/1", request.getBillId()))
                .copyIndicator(Boolean.FALSE)
                .issueDate(request.getBillDate().format(dateFormat))
                .issueTime(request.getBillTime().format(timeFormat))
                .dueDate(request.getDueDate().format(dateFormat))
                .invoiceTypeCode("380")
                .notes(nullIfBlank(request.getNote()) != null ? List.of(request.getNote()) : null)
                .documentCurrencyCode(computed.cur())
                .invoicePeriod(UblInvoicePeriod.builder()
                        .startDate(request.getBillDate().withDayOfMonth(1).format(dateFormat))
                        .endDate(request.getBillDate().format(dateFormat))
                        .build())
                .orderReference(nullIfBlank(request.getOrderNumber()) != null
                        ? UblOrderReference.builder().id(request.getOrderNumber()).build()
                        : null)
                .accountingSupplierParty(buildSupplierParty())
                .accountingCustomerParty(UblAccountingCustomerParty.builder()
                        .party(UblParty.builder()
                                .endpointId(UblEndpointId.builder().schemeId("9934").value(buyerOib).build())
                                .partyName(UblPartyName.builder().name(buyerName).build())
                                .postalAddress(UblPostalAddress.builder()
                                        .streetName(buyerStreet)
                                        .cityName(buyerCity)
                                        .postalZone(buyerPostalZone)
                                        .country(UblPostalAddress.Country.builder()
                                                .identificationCode(tenant.getCountryCode())
                                                .build())
                                        .build())
                                .partyTaxScheme(UblPartyTaxScheme.builder()
                                        .companyId("HR" + buyerOib)
                                        .taxScheme(UblTaxScheme.vat())
                                        .build())
                                .partyLegalEntity(UblPartyLegalEntity.builder()
                                        .registrationName(buyerName)
                                        .companyId(buyerOib)
                                        .build())
                                .build())
                        .build())
                .paymentMeans(UblPaymentMeans.builder()
                        .paymentMeansCode(PaymentMeans.CreditTransfer.getCode())
                        .paymentDueDate(request.getDueDate().format(dateFormat))
                        .paymentChannelCode("IBAN")
                        .instructionNote(String.format("račun %d/1/1", request.getBillId()))
                        .paymentId(computed.paymentId())
                        .payeeFinancialAccount(UblPaymentMeans.Account.builder()
                                .id(tenant.getIban())
                                .currencyCode(computed.cur())
                                .build())
                        .build())
                .taxTotal(UblTaxTotal.builder()
                        .taxAmount(UblAmount.builder().currencyId(computed.cur()).value(computed.taxTotalAmount()).build())
                        .taxSubtotals(computed.taxSubtotals().stream()
                                .map(sub -> UblTaxSubtotal.builder()
                                        .taxableAmount(UblAmount.builder().currencyId(computed.cur()).value(sub.taxableAmount()).build())
                                        .taxAmount(UblAmount.builder().currencyId(computed.cur()).value(sub.taxAmount()).build())
                                        .taxCategory(UblTaxCategory.builder()
                                                .id(sub.categoryId())
                                                .percent(sub.percent())
                                                .taxExemptionReason(sub.taxExemptionReason())
                                                .taxScheme(UblTaxScheme.vat())
                                                .build())
                                        .build())
                                .toList())
                        .build())
                .legalMonetaryTotal(UblLegalMonetaryTotal.builder()
                        .lineExtensionAmount(UblAmount.builder().currencyId(computed.cur()).value(computed.monetaryTotal().lineExtensionAmount()).build())
                        .taxExclusiveAmount(UblAmount.builder().currencyId(computed.cur()).value(computed.monetaryTotal().taxExclusiveAmount()).build())
                        .taxInclusiveAmount(UblAmount.builder().currencyId(computed.cur()).value(computed.monetaryTotal().taxInclusiveAmount()).build())
                        .prepaidAmount(UblAmount.builder().currencyId(computed.cur()).value(computed.monetaryTotal().prepaidAmount()).build())
                        .payableAmount(UblAmount.builder().currencyId(computed.cur()).value(computed.monetaryTotal().payableAmount()).build())
                        .build())
                .invoiceLines(computed.lines().stream()
                        .map(line -> {
                            VatCategory vatCat = VatCategory.fromId(line.vatCategory());
                            String vatName = vatCat != null ? vatCat.getVatName() : "";
                            String vatPercent = vatCat != null ? fmtRate(vatCat.getRate()) : "0.0";
                            return UblInvoiceLine.builder()
                                    .id(String.valueOf(line.id()))
                                    .invoicedQuantity(UblQuantity.builder()
                                            .unitCode(line.unitCode())
                                            .value(line.quantity())
                                            .build())
                                    .lineExtensionAmount(UblAmount.builder()
                                            .currencyId(computed.cur())
                                            .value(line.lineExtensionAmount())
                                            .build())
                                    .item(UblItem.builder()
                                            .description(line.description())
                                            .name(line.name())
                                            .commodityClassification(UblCommodityClassification.builder()
                                                    .itemClassificationCode(UblClassificationCode.builder()
                                                            .listId("CG")
                                                            .value(line.classificationCode())
                                                            .build())
                                                    .build())
                                            .classifiedTaxCategory(UblClassifiedTaxCategory.builder()
                                                    .id(line.vatCategory())
                                                    .name(vatName)
                                                    .percent(vatPercent)
                                                    .taxScheme(UblTaxScheme.vat())
                                                    .build())
                                            .build())
                                    .price(UblPrice.builder()
                                            .priceAmount(UblAmount.builder()
                                                    .currencyId(computed.cur())
                                                    .value(line.unitPrice())
                                                    .build())
                                            .baseQuantity(UblQuantity.builder()
                                                    .unitCode(line.unitCode())
                                                    .value("1")
                                                    .build())
                                            .build())
                                    .build();
                        })
                        .toList())
                .additionalDocumentReferences(buildAdditionalDocumentReferences(request, computed, businessEntity))
                .build();
    }

    private UblInvoice toCancellationUblInvoice(UblInvoice orig, int newBillId) {
        String cancelNote = BillCancellationLinker.cancelNote(orig.getId());
        String cur = orig.getDocumentCurrencyCode() != null ? orig.getDocumentCurrencyCode() : "EUR";
        UblPaymentMeans origPm = orig.getPaymentMeans();
        ComputedAmounts computed = computeAmounts(F2BillRequest.builder()
                .billId(newBillId)
                .items(orig.getInvoiceLines().stream()
                        .map(line -> BillItemRequest.builder()
                                .billItemName(line.getItem().getName())
                                .billItemDescription(line.getItem().getDescription())
                                .baseAmount(new BigDecimal(line.getLineExtensionAmount().getValue()).abs())
                                .build())
                        .toList())
                .vatCategory(VatCategory.fromId(orig.getTaxTotal().getTaxSubtotals().getFirst().getTaxCategory().getId()))
                .build(), Boolean.TRUE);

        return UblInvoice.builder()
                .ublExtensions(UblExtensions.empty())
                .customizationId(CUSTOMIZATION_ID)
                .profileId("P10")
                .id(String.format("%d/1/1", newBillId))
                .copyIndicator(Boolean.FALSE)
                .issueDate(orig.getIssueDate())
                .issueTime(orig.getIssueTime())
                .dueDate(orig.getDueDate())
                .invoiceTypeCode("384")
                .notes(orig.getNotes())
                .documentCurrencyCode(cur)
                .invoicePeriod(orig.getInvoicePeriod())
                .orderReference(orig.getOrderReference())
                .billingReferences(List.of(UblBillingReference.builder()
                        .invoiceDocumentReference(UblBillingReference.InvoiceDocumentReference.builder()
                                .id(orig.getId())
                                .issueDate(orig.getIssueDate())
                                .build())
                        .build()))
                .accountingSupplierParty(buildSupplierParty())
                .accountingCustomerParty(orig.getAccountingCustomerParty())
                .paymentMeans(origPm == null ? null : UblPaymentMeans.builder()
                        .paymentMeansCode(origPm.getPaymentMeansCode())
                        .paymentDueDate(origPm.getPaymentDueDate())
                        .paymentChannelCode(origPm.getPaymentChannelCode())
                        .instructionNote(cancelNote)
                        .paymentId(computed.paymentId())
                        .payeeFinancialAccount(origPm.getPayeeFinancialAccount())
                        .build())
                .taxTotal(UblTaxTotal.builder()
                        .taxAmount(UblAmount.builder().currencyId(cur).value(computed.taxTotalAmount()).build())
                        .taxSubtotals(computed.taxSubtotals().stream()
                                .map(sub -> UblTaxSubtotal.builder()
                                        .taxableAmount(UblAmount.builder().currencyId(cur).value(sub.taxableAmount()).build())
                                        .taxAmount(UblAmount.builder().currencyId(cur).value(sub.taxAmount()).build())
                                        .taxCategory(UblTaxCategory.builder()
                                                .id(sub.categoryId())
                                                .percent(sub.percent())
                                                .taxExemptionReason(sub.taxExemptionReason())
                                                .taxScheme(UblTaxScheme.vat())
                                                .build())
                                        .build())
                                .toList())
                        .build())
                .legalMonetaryTotal(UblLegalMonetaryTotal.builder()
                        .lineExtensionAmount(UblAmount.builder().currencyId(cur).value(computed.monetaryTotal().lineExtensionAmount()).build())
                        .taxExclusiveAmount(UblAmount.builder().currencyId(cur).value(computed.monetaryTotal().taxExclusiveAmount()).build())
                        .taxInclusiveAmount(UblAmount.builder().currencyId(cur).value(computed.monetaryTotal().taxInclusiveAmount()).build())
                        .prepaidAmount(UblAmount.builder().currencyId(cur).value(computed.monetaryTotal().prepaidAmount()).build())
                        .payableAmount(UblAmount.builder().currencyId(cur).value(computed.monetaryTotal().payableAmount()).build())
                        .build())
                .invoiceLines(computed.lines().stream()
                        .map(line -> {
                            VatCategory vatCat = VatCategory.fromId(line.vatCategory());
                            String vatName = vatCat != null ? vatCat.getVatName() : "";
                            String vatPercent = vatCat != null ? fmtRate(vatCat.getRate()) : "0.0";
                            return UblInvoiceLine.builder()
                                    .id(String.valueOf(line.id()))
                                    .invoicedQuantity(UblQuantity.builder()
                                            .unitCode(line.unitCode())
                                            .value(line.quantity())
                                            .build())
                                    .lineExtensionAmount(UblAmount.builder()
                                            .currencyId(cur)
                                            .value(line.lineExtensionAmount())
                                            .build())
                                    .item(UblItem.builder()
                                            .description(line.description())
                                            .name(line.name())
                                            .commodityClassification(UblCommodityClassification.builder()
                                                    .itemClassificationCode(UblClassificationCode.builder()
                                                            .listId("CG")
                                                            .value(line.classificationCode())
                                                            .build())
                                                    .build())
                                            .classifiedTaxCategory(UblClassifiedTaxCategory.builder()
                                                    .id(line.vatCategory())
                                                    .name(vatName)
                                                    .percent(vatPercent)
                                                    .taxScheme(UblTaxScheme.vat())
                                                    .build())
                                            .build())
                                    .price(UblPrice.builder()
                                            .priceAmount(UblAmount.builder()
                                                    .currencyId(cur)
                                                    .value(line.unitPrice())
                                                    .build())
                                            .baseQuantity(UblQuantity.builder()
                                                    .unitCode(line.unitCode())
                                                    .value("1")
                                                    .build())
                                            .build())
                                    .build();
                        })
                        .toList())
                .build();
    }

    private UblAccountingSupplierParty buildSupplierParty() {
        TenantEntity tenant = tenantService.get();
        return UblAccountingSupplierParty.builder()
                .party(UblParty.builder()
                        .endpointId(UblEndpointId.builder().schemeId("9934").value(tenant.getOib()).build())
                        .partyName(UblPartyName.builder().name(tenant.getName()).build())
                        .postalAddress(UblPostalAddress.builder()
                                .streetName(tenant.getStreet())
                                .cityName(tenant.getCity())
                                .postalZone(tenant.getPostalZone())
                                .country(UblPostalAddress.Country.builder()
                                        .identificationCode(tenant.getCountryCode())
                                        .build())
                                .build())
                        .partyTaxScheme(UblPartyTaxScheme.builder()
                                .companyId("HR" + tenant.getOib())
                                .taxScheme(UblTaxScheme.vat())
                                .build())
                        .partyLegalEntity(UblPartyLegalEntity.builder()
                                .registrationName(tenant.getName())
                                .companyId(tenant.getOib())
                                .companyLegalForm(tenant.getName())
                                .build())
                        .contact(UblContact.builder()
                                .name(tenant.getContactName())
                                .telephone(tenant.getPhone())
                                .electronicMail(tenant.getEmail())
                                .build())
                        .build())
                .sellerContact(UblSellerContact.builder()
                        .id(tenant.getContactOib())
                        .name(tenant.getContactName())
                        .build())
                .build();
    }

    private UblAdditionalDocumentReference.Attachment.EmbeddedDocumentBinaryObject createXmlReport(F2BillRequest request, ComputedAmounts computedAmounts, Optional<BusinessEntity> businessEntity) {
        TenantEntity tenant = tenantService.get();
        String buyerOib = businessEntity.map(BusinessEntity::oib).orElse(request.getBuyerOib());
        String buyerName = businessEntity.map(BusinessEntity::name).orElse(request.getBuyerName());
        String buyerStreet = businessEntity.map(BusinessEntity::headquatersAddress).orElse(request.getBuyerAddress());
        String buyerCity = businessEntity.map(BusinessEntity::headquatersCity).orElse(request.getBuyerCity());
        String buyerPostalZone = businessEntity.map(BusinessEntity::headquatersZip).orElse(request.getBuyerPostalCode());
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy.");
        DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern("HH:mm");
        PaymentParty buyerParty = PaymentParty.builder()
                .name(buyerName)
                .address(buyerStreet)
                .city(buyerCity)
                .postalZone(buyerPostalZone)
                .build();
        ApiResponse apiResponse = eposlovanjeUtilClient.generatePdf417(paymentInfoMapper.toPaymentInfo(
                tenant,
                buyerParty,
                computedAmounts.cur(),
                new BigDecimal(computedAmounts.monetaryTotal().taxInclusiveAmount()).doubleValue(),
                HrPaymentReferenceService.extractHrModel(computedAmounts.paymentId()),
                HrPaymentReferenceService.trimHrPrefix(computedAmounts.paymentId()),
                String.format("račun %d/1/1", request.getBillId())
        ));
        BillRequest pdfBillRequest = BillRequest.builder()
                .billNumber(String.format("%d/1/1", request.getBillId()))
                .billDate(request.getBillDate().format(dateFormatter))
                .billTime(request.getBillTime().format(timeFormatter))
                .billBasePrice(computedAmounts.monetaryTotal().taxExclusiveAmount().replace('.', ','))
                .billPdvPrice(computedAmounts.taxTotalAmount().replace('.', ','))
                .billTotalPrice(computedAmounts.monetaryTotal().taxInclusiveAmount().replace('.', ','))
                .items(computedAmounts.lines().stream()
                        .map(line -> BillPdfItemDto.builder()
                                .name(line.name())
                                .description(line.description())
                                .basePrice(line.lineExtensionAmount().replace('.', ','))
                                .build())
                        .toList())
                .billTotalText(NumberToWordsService.asWords(new BigDecimal(computedAmounts.monetaryTotal().taxInclusiveAmount())))
                .paymentDays(ChronoUnit.DAYS.between(request.getDueDate(), request.getBillDate()))
                .recipientName(buyerName)
                .recipientOib(buyerOib)
                .recipientAddress(buyerStreet)
                .recipientCity(buyerCity)
                .recipientPost(buyerPostalZone)
                .billReverseCharge(request.getVatCategory().equals(VatCategory.ReverseCharge))
                .pdf417Image(apiResponse.message())
                .assets(tenantHubAssetService.assetUrls(HubAssetType.OUTGOING_BILL, HubAssetType.LOGO))
                .build();
        byte[] pdfBytes = hubBillRenderer.renderBill(pdfBillRequest);
        String filename = pdfBillRequest.billNumber().replace('/', '-').replace('\\', '-') + ".pdf";
        return UblAdditionalDocumentReference.Attachment.EmbeddedDocumentBinaryObject.builder()
                .mimeCode("application/pdf")
                .filename(filename)
                .value(Base64.getEncoder().encodeToString(pdfBytes))
                .build();
    }

    private List<UblAdditionalDocumentReference> buildAdditionalDocumentReferences(F2BillRequest request, ComputedAmounts computed, Optional<BusinessEntity> businessEntity) {
        List<UblAdditionalDocumentReference> references = new ArrayList<>();
        references.add(UblAdditionalDocumentReference.builder()
                .id("1")
                .attachment(UblAdditionalDocumentReference.Attachment.builder()
                        .embeddedDocumentBinaryObject(createXmlReport(request, computed, businessEntity))
                        .build())
                .build());
        if (request.getOrderDocumentBytes() != null) {
            references.add(UblAdditionalDocumentReference.builder()
                    .id("2")
                    .attachment(UblAdditionalDocumentReference.Attachment.builder()
                            .embeddedDocumentBinaryObject(UblAdditionalDocumentReference.Attachment.EmbeddedDocumentBinaryObject.builder()
                                    .mimeCode("application/pdf")
                                    .filename(request.getOrderDocumentFilename())
                                    .value(Base64.getEncoder().encodeToString(request.getOrderDocumentBytes()))
                                    .build())
                            .build())
                    .build());
        }
        return references;
    }

    private static String nullIfBlank(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }

    private static String fmtRate(BigDecimal rate) {
        if (rate.remainder(BigDecimal.ONE).compareTo(BigDecimal.ZERO) == 0) {
            return String.format("%.1f", rate);
        }
        return rate.stripTrailingZeros().toPlainString();
    }
}