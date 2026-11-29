package hr.bill.spring_bill.clients.bill_pdf;

import hr.bill.spring_bill.dto.bill_pdf.request.*;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * hub-bill's render endpoints. With {@code outputUrl} (a presigned S3 PUT URL) hub-bill uploads the
 * PDF there and answers 204 with an empty body; with {@code null} it returns the PDF itself.
 * Use {@link hr.bill.spring_bill.service.HubBillRenderer} rather than calling this directly.
 */
@FeignClient(
        name = "bill-pdf",
        url = "${bill.hub-url}",
        configuration = HubBillClientConfig.class
)
public interface BillPdfClient {

    String OUTPUT_URL_HEADER = "X-Output-Url";

    @GetMapping("")
    String ping();

    @PostMapping("/reports/bill")
    byte[] renderBill(@RequestHeader(value = OUTPUT_URL_HEADER, required = false) String outputUrl,
                      @RequestBody BillRequest req);

    @PostMapping("/reports/bill-with-details")
    byte[] renderBillWithDetails(@RequestHeader(value = OUTPUT_URL_HEADER, required = false) String outputUrl,
                                 @RequestBody BillWithDetailsRequest req);

    @PostMapping("/reports/incoming-invoice")
    byte[] renderIncomingInvoice(@RequestHeader(value = OUTPUT_URL_HEADER, required = false) String outputUrl,
                                 @RequestBody IncomingInvoiceRequest req);

    @PostMapping("/reports/pos-transaction")
    byte[] renderPosTransaction(@RequestHeader(value = OUTPUT_URL_HEADER, required = false) String outputUrl,
                                @RequestBody PosTransactionRequest req);

    @PostMapping("/reports/disbursement")
    byte[] renderDisbursement(@RequestHeader(value = OUTPUT_URL_HEADER, required = false) String outputUrl,
                              @RequestBody DisbursementRequest req);

    @PostMapping("/reports/deposit")
    byte[] renderDeposit(@RequestHeader(value = OUTPUT_URL_HEADER, required = false) String outputUrl,
                         @RequestBody DepositRequest req);

    @PostMapping("/reports/bank-statement")
    byte[] renderBankStatement(@RequestHeader(value = OUTPUT_URL_HEADER, required = false) String outputUrl,
                               @RequestBody BankStatementRequest req);
}
