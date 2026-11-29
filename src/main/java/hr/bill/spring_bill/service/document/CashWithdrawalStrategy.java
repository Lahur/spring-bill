package hr.bill.spring_bill.service.document;

import hr.bill.spring_bill.service.HubBillRenderer;
import hr.bill.spring_bill.model.enums.HubAssetType;
import hr.bill.spring_bill.service.TenantHubAssetService;
import hr.bill.spring_bill.model.TenantEntity;
import hr.bill.spring_bill.service.TenantService;
import hr.bill.spring_bill.dao.CashWithdrawalBalanceRepository;
import hr.bill.spring_bill.dto.bill_pdf.request.DepositRequest;
import hr.bill.spring_bill.dto.bill_pdf.request.DisbursementRequest;
import hr.bill.spring_bill.dto.web.BillReportType;
import hr.bill.spring_bill.exception.NotFoundException;
import hr.bill.spring_bill.model.CashWithdrawalBalanceEntity;
import hr.bill.spring_bill.service.NumberToWordsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class CashWithdrawalStrategy implements DocumentStrategy {

    private final CashWithdrawalBalanceRepository cashWithdrawalBalanceRepository;

    private final HubBillRenderer hubBillRenderer;

    private final TenantHubAssetService tenantHubAssetService;

    private final TenantService tenantService;

    @Override
    public BillReportType getType() {
        return BillReportType.CASH_WITHDRAWAL;
    }

    @Override
    public BillDocument createDocument(String id) {
        TenantEntity tenant = tenantService.get();
        log.debug("Creating document for cash withdrawal {}", id);
        CashWithdrawalBalanceEntity entity = cashWithdrawalBalanceRepository.findById(UUID.fromString(id))
                .orElseThrow(() -> new NotFoundException("Cash withdrawal not found for id: " + id));

        if (entity.getDisbursementNumber() == null || entity.getDepositNumber() == null) {
            throw new IllegalStateException(
                    "Cash withdrawal " + id + " has no disbursement/deposit number assigned; re-import its bank statement");
        }
        int disbursementNumber = entity.getDisbursementNumber();
        int depositNumber = entity.getDepositNumber();

        byte[] disbursement = hubBillRenderer.renderDisbursement(DisbursementRequest.builder()
                .disbursementNumber(String.valueOf(disbursementNumber))
                .amount(formatAmount(entity.getTotal()))
                .amountInWords(NumberToWordsService.asWords(entity.getTotal()))
                .day(formatDate(entity.getBankTransaction().getTransactionDate()))
                .place(tenant.getCity())
                .purpose("materijalni troškovi")
                .recipientName(tenant.getContactName())
                .year(formatYear(entity.getBankTransaction().getTransactionDate()))
                .assets(tenantHubAssetService.assetUrls(
                        HubAssetType.DEFAULT_SIGNATURE, HubAssetType.DEFAULT_SIGNATURE_WITH_STAMP))
                .build());
        byte[] deposit = hubBillRenderer.renderDeposit(DepositRequest.builder()
                .depositNumber(String.valueOf(depositNumber))
                .amount(formatAmount(entity.getTotal()))
                .amountInWords(NumberToWordsService.asWords(entity.getTotal()))
                .amountReceived("MASTERCARD")
                .purpose("materijalni troškovi")
                .place(tenant.getCity())
                .day(formatDate(entity.getBankTransaction().getTransactionDate()))
                .year(formatYear(entity.getBankTransaction().getTransactionDate()))
                .assets(tenantHubAssetService.assetUrls(
                        HubAssetType.DEFAULT_SIGNATURE, HubAssetType.DEFAULT_SIGNATURE_WITH_STAMP))
                .build());

        return BillDocument.builder()
                .content(merge(deposit, disbursement))
                .filename("cash-withdrawal-" + entity.getId())
                .build();
    }

    private byte[] merge(byte[]... pdfs) {
        try {
            PDFMergerUtility merger = new PDFMergerUtility();
            ByteArrayOutputStream mergedOutput = new ByteArrayOutputStream();
            merger.setDestinationStream(mergedOutput);
            for (byte[] pdf : pdfs) {
                merger.addSource(new RandomAccessReadBuffer(pdf));
            }
            merger.mergeDocuments(IOUtils.createMemoryOnlyStreamCache());
            return mergedOutput.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String formatAmount(BigDecimal amount) {
        if (amount == null) {
            return null;
        }
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.forLanguageTag("hr"));
        symbols.setGroupingSeparator('.');
        symbols.setDecimalSeparator(',');
        DecimalFormat format = new DecimalFormat("#,##0.00", symbols);
        return format.format(amount.setScale(2, RoundingMode.HALF_UP));
    }

    private String formatDate(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.format(DateTimeFormatter.ofPattern("dd.MM."));
    }

    private String formatYear(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.format(DateTimeFormatter.ofPattern("yy"));
    }

    @Override
    public void incrementSentCount(String id) {
        log.debug("Incrementing sent count for cash withdrawal {}", id);
        CashWithdrawalBalanceEntity entity = cashWithdrawalBalanceRepository.findById(UUID.fromString(id))
                .orElseThrow(() -> new NotFoundException("Cash withdrawal not found for id: " + id));
        entity.setSentCount(entity.getSentCount() + 1);
        cashWithdrawalBalanceRepository.save(entity);
    }
}
