package hr.bill.spring_bill.service.document;

import hr.bill.spring_bill.dao.BillRepository;
import hr.bill.spring_bill.dto.web.bill.BillResponse;
import hr.bill.spring_bill.model.BillEntity;
import hr.bill.spring_bill.model.enums.BillType;
import hr.bill.spring_bill.xml.ubl.model.UblBillingReference;
import hr.bill.spring_bill.xml.ubl.model.UblInvoice;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Connects storno bills with the bills they cancel. */
@Service
@RequiredArgsConstructor
public class BillCancellationLinker {

    private static final String CORRECTIVE_INVOICE = "384";

    // Stornos sent before BillingReference was added name the cancelled bill only in this note.
    private static final Pattern CANCEL_NOTE = Pattern.compile("^storno rčn\\. (\\S+)\\.$");

    private final BillRepository repository;

    /** Bill numbers restart every year. A storno is issued with the date of the bill it cancels, so the year matches. */
    private record BillKey(String fullBillId, int year) {
        static BillKey of(String fullBillId, LocalDateTime billDate) {
            return new BillKey(fullBillId, billDate.getYear());
        }

        static BillKey of(BillResponse bill) {
            return of(bill.fullBillId(), bill.billDate());
        }
    }

    private record Storno(Long systemId, BillKey key, BillKey cancelledKey) {
        static Storno of(BillEntity bill) {
            return new Storno(bill.getSystemId(), BillKey.of(bill.getFullBillId(), bill.getBillDate()),
                    BillKey.of(bill.getCancelledBillFullId(), bill.getBillDate()));
        }

        static Storno of(BillResponse bill) {
            return new Storno(bill.systemId(), BillKey.of(bill), BillKey.of(bill.cancelsBillId(), bill.billDate()));
        }
    }

    /** The payment instruction note put on the storno of the given bill. */
    public static String cancelNote(String cancelledBillId) {
        return "storno rčn. " + cancelledBillId + ".";
    }

    /** The number of the bill that the given invoice cancels, or null if it isn't a storno. */
    public static String cancelledBillId(UblInvoice invoice) {
        if (!CORRECTIVE_INVOICE.equals(invoice.getInvoiceTypeCode()) || !isNegative(invoice)) {
            return null;
        }
        if (invoice.getBillingReferences() != null) {
            String referenced = invoice.getBillingReferences().stream()
                    .map(UblBillingReference::getInvoiceDocumentReference)
                    .filter(Objects::nonNull)
                    .map(UblBillingReference.InvoiceDocumentReference::getId)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null);
            if (referenced != null) {
                return referenced;
            }
        }
        String note = invoice.getPaymentMeans() == null ? null : invoice.getPaymentMeans().getInstructionNote();
        if (note == null) {
            return null;
        }
        Matcher matcher = CANCEL_NOTE.matcher(note.trim());
        return matcher.matches() ? matcher.group(1) : null;
    }

    /**
     * Nests every cancelled bill under its storno, using the locally stored stornos and any
     * {@code cancelsBillId} already set on the given bills. A cancelled bill whose
     * storno isn't among the given bills stays in the list, with only {@code cancelledByBillId} set.
     */
    public List<BillResponse> link(List<BillResponse> bills, BillType billType) {
        List<Storno> stornos = Stream.concat(
                        repository.findAllByBillTypeAndCancelledBillFullIdIsNotNullOrderBySystemIdAsc(billType).stream()
                                .map(Storno::of),
                        bills.stream().filter(bill -> bill.cancelsBillId() != null).map(Storno::of))
                .sorted(Comparator.comparing(Storno::systemId))
                .toList();
        if (stornos.isEmpty()) {
            return bills;
        }
        Map<BillKey, BillKey> cancels = new HashMap<>();
        Map<BillKey, BillKey> cancelledBy = new HashMap<>();
        for (Storno storno : stornos) {
            cancels.put(storno.key(), storno.cancelledKey());
            // If a bill was cancelled more than once, the latest storno wins.
            cancelledBy.put(storno.cancelledKey(), storno.key());
        }
        Set<BillKey> listed = bills.stream().map(BillKey::of).collect(Collectors.toSet());
        Map<BillKey, BillResponse> cancelledBills = new HashMap<>();
        for (BillResponse bill : bills) {
            BillKey stornoKey = cancelledBy.get(BillKey.of(bill));
            if (stornoKey != null) {
                cancelledBills.put(BillKey.of(bill), bill.toBuilder().cancelledByBillId(stornoKey.fullBillId()).build());
            }
        }
        List<BillResponse> linked = new ArrayList<>();
        for (BillResponse bill : bills) {
            BillKey key = BillKey.of(bill);
            BillKey stornoKey = cancelledBy.get(key);
            if (stornoKey != null && listed.contains(stornoKey)) {
                continue;
            }
            BillKey cancelledKey = cancels.get(key);
            if (cancelledKey == null) {
                linked.add(cancelledBills.getOrDefault(key, bill));
                continue;
            }
            boolean nests = key.equals(cancelledBy.get(cancelledKey));
            linked.add(bill.toBuilder()
                    .cancelsBillId(cancelledKey.fullBillId())
                    .cancelledBill(nests ? cancelledBills.get(cancelledKey) : null)
                    .build());
        }
        return linked;
    }

    private static boolean isNegative(UblInvoice invoice) {
        return invoice.getLegalMonetaryTotal() != null
                && invoice.getLegalMonetaryTotal().getTaxInclusiveAmount() != null
                && new BigDecimal(invoice.getLegalMonetaryTotal().getTaxInclusiveAmount().getValue()).signum() < 0;
    }
}
