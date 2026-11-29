package hr.bill.spring_bill.service;

import hr.bill.spring_bill.clients.bill_pdf.BillPdfClient;
import hr.bill.spring_bill.config.hub.HubProperties;
import hr.bill.spring_bill.dto.bill_pdf.request.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;
import java.util.function.Function;

/**
 * Renders PDFs through hub-bill. With {@code bill.hub.render-to-storage}, hub-bill uploads each PDF
 * to a one-off key under {@code tmp/renders/} via a presigned URL; it's read back and deleted right
 * away (the bucket's {@code tmp/} lifecycle rule expires anything left behind). Otherwise the PDF
 * comes back in the response.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(HubProperties.class)
public class HubBillRenderer {

    private static final Duration UPLOAD_URL_TTL = Duration.ofMinutes(10);

    private static final String PDF = "application/pdf";

    private final BillPdfClient billPdfClient;

    private final S3StorageService s3StorageService;

    private final HubProperties hubProperties;

    public byte[] renderBill(BillRequest req) {
        return render(url -> billPdfClient.renderBill(url, req));
    }

    public byte[] renderBillWithDetails(BillWithDetailsRequest req) {
        return render(url -> billPdfClient.renderBillWithDetails(url, req));
    }

    public byte[] renderIncomingInvoice(IncomingInvoiceRequest req) {
        return render(url -> billPdfClient.renderIncomingInvoice(url, req));
    }

    public byte[] renderPosTransaction(PosTransactionRequest req) {
        return render(url -> billPdfClient.renderPosTransaction(url, req));
    }

    public byte[] renderDisbursement(DisbursementRequest req) {
        return render(url -> billPdfClient.renderDisbursement(url, req));
    }

    public byte[] renderDeposit(DepositRequest req) {
        return render(url -> billPdfClient.renderDeposit(url, req));
    }

    public byte[] renderBankStatement(BankStatementRequest req) {
        return render(url -> billPdfClient.renderBankStatement(url, req));
    }

    private byte[] render(Function<String, byte[]> call) {
        if (!hubProperties.renderToStorage()) {
            return call.apply(null);
        }
        String key = "tmp/renders/" + UUID.randomUUID() + ".pdf";
        call.apply(s3StorageService.presignPut(key, UPLOAD_URL_TTL, PDF));
        try {
            return s3StorageService.download(key);
        } finally {
            try {
                s3StorageService.delete(key);
            } catch (RuntimeException e) {
                log.warn("Failed to delete rendered PDF {}; the bucket lifecycle rule will expire it", key, e);
            }
        }
    }
}
