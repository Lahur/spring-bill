package hr.bill.spring_bill.service.document;

import hr.bill.spring_bill.clients.eposlovanje.EposlovanjeClient;
import hr.bill.spring_bill.config.JacksonConfig;
import hr.bill.spring_bill.dao.BillRepository;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.common.DocumentStatus;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.request.DocumentSendRequest;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.request.EReportingReportDocumentRequest;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.response.DocumentGetResponse;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.response.DocumentStatusResponse;
import hr.bill.spring_bill.dto.web.bill.BillResponse;
import hr.bill.spring_bill.dto.web.bill.BillSearchParams;
import hr.bill.spring_bill.mapper.BillEntityMapper;
import hr.bill.spring_bill.model.BillEntity;
import hr.bill.spring_bill.model.TenantEntity;
import hr.bill.spring_bill.model.enums.BillType;
import hr.bill.spring_bill.service.TenantService;
import hr.bill.spring_bill.service.UblXmlService;
import hr.bill.spring_bill.xml.ubl.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BillCancellationTest {

    @Mock
    private EposlovanjeClient eposlovanjeClient;

    @Mock
    private TenantService tenantService;

    @Mock
    private BillRepository repository;

    @Spy
    private UblXmlService ublXmlService = new UblXmlService(new JacksonConfig().xmlMapper());

    @Spy
    private BillEntityMapper billEntityMapper = Mappers.getMapper(BillEntityMapper.class);

    @Mock
    private PaymentReferenceMatcher paymentReferenceMatcher;

    @Spy
    private BillCancellationLinker billCancellationLinker = new BillCancellationLinker(null);

    @InjectMocks
    private F2OutgoingStrategy f2OutgoingStrategy;

    @InjectMocks
    private F2ReportStrategy f2ReportStrategy;

    @BeforeEach
    void stubOriginalBill() {
        when(tenantService.get()).thenReturn(TenantEntity.builder()
                .oib("31728187872").name("Test Supplier d.o.o.").street("Test Street 1").city("Zagreb")
                .postalZone("10000").countryCode("HR").contactOib("73660371074").contactName("Test Contact")
                .phone("+385000000000").email("test@example.com").iban("HR8823600001109999001").build());
        DocumentGetResponse original = mock(DocumentGetResponse.class);
        String originalXml = ublXmlService.generateXml(originalInvoice());
        when(original.document()).thenReturn(originalXml);
        when(eposlovanjeClient.getDocument(1L)).thenReturn(original);
        DocumentStatusResponse storno = mock(DocumentStatusResponse.class);
        when(storno.id()).thenReturn(2L);
        when(storno.documentId()).thenReturn("152/1/1");
        when(storno.issuedOn()).thenReturn("2026-12-28T08:00:00");
        when(storno.amount()).thenReturn(-125.0);
        when(storno.status()).thenReturn(DocumentStatus.NaSlanju);
        when(eposlovanjeClient.getOutgoingDocuments(any())).thenReturn(List.of(storno));
        when(repository.save(any(BillEntity.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void f2StornoReferencesTheCancelledBill() {
        BillResponse response = f2OutgoingStrategy.cancel("1", "152");

        ArgumentCaptor<DocumentSendRequest> sent = ArgumentCaptor.forClass(DocumentSendRequest.class);
        verify(eposlovanjeClient).sendDocument(sent.capture());
        assertStorno(sent.getValue().document(), response);
    }

    @Test
    void f2ReportStornoReferencesTheCancelledBill() {
        BillResponse response = f2ReportStrategy.cancel("1", "152");

        ArgumentCaptor<EReportingReportDocumentRequest> sent = ArgumentCaptor.forClass(EReportingReportDocumentRequest.class);
        verify(eposlovanjeClient).reportDocument(sent.capture());
        assertStorno(sent.getValue().document(), response);
    }

    private void assertStorno(String xml, BillResponse response) {
        UblInvoice storno = ublXmlService.parse(xml);
        UblBillingReference.InvoiceDocumentReference reference =
                storno.getBillingReferences().getFirst().getInvoiceDocumentReference();
        assertThat(reference.getId()).isEqualTo("150/1/1");
        assertThat(reference.getIssueDate()).isEqualTo("2026-12-28");
        assertThat(storno.getPaymentMeans().getPaymentId()).isEqualTo("HR00 152-1-1");
        assertThat(xml.indexOf("BillingReference"))
                .isGreaterThan(xml.indexOf("OrderReference"))
                .isLessThan(xml.indexOf("AccountingSupplierParty"));
        assertThat(BillCancellationLinker.cancelledBillId(storno)).isEqualTo("150/1/1");

        ArgumentCaptor<BillEntity> saved = ArgumentCaptor.forClass(BillEntity.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getCancelledBillFullId()).isEqualTo("150/1/1");
        assertThat(saved.getValue().getPaymentReference()).isEqualTo("HR00152-1-1");
        assertThat(response.cancelsBillId()).isEqualTo("150/1/1");
    }

    @Test
    void syncStoresTheLinkOfNewStornos() {
        stubStornoDocument("storno rčn. 150/1/1.");

        f2OutgoingStrategy.sync();

        assertThat(syncedBill().getCancelledBillFullId()).isEqualTo("150/1/1");
    }

    @Test
    void syncStoresNoLinkForOrdinaryBills() {
        DocumentGetResponse ordinary = eposlovanjeClient.getDocument(1L);
        when(eposlovanjeClient.getDocument(2L)).thenReturn(ordinary);

        f2OutgoingStrategy.sync();

        assertThat(syncedBill().getCancelledBillFullId()).isNull();
    }

    @Test
    void syncKeepsTheLinkOfStoredStornos() {
        BillEntity stored = BillEntity.builder().systemId(2L).fullBillId("152/1/1").cancelledBillFullId("150/1/1").build();
        when(repository.findBySystemIdAndBillType(2L, BillType.F2_BILL)).thenReturn(Optional.of(stored));

        f2OutgoingStrategy.sync();

        assertThat(syncedBill().getCancelledBillFullId()).isEqualTo("150/1/1");
        verify(eposlovanjeClient, never()).getDocument(2L);
    }

    @Test
    void filterReadsTheLinkFromTheDocumentWhenTheStornoIsNotStored() {
        stubStornoDocument("storno rčn. 150/1/1.");

        List<BillResponse> bills = filterOriginalAndStorno();

        assertThat(bills).singleElement().satisfies(storno -> {
            assertThat(storno.fullBillId()).isEqualTo("152/1/1");
            assertThat(storno.cancelledBill().fullBillId()).isEqualTo("150/1/1");
        });
        verify(eposlovanjeClient, never()).getDocument(1L);
    }

    @Test
    void filterDoesNotFetchTheDocumentOfStoredStornos() {
        BillEntity stored = BillEntity.builder().systemId(2L).fullBillId("152/1/1").cancelledBillFullId("150/1/1")
                .billDate(LocalDateTime.of(2026, 12, 28, 8, 0)).build();
        when(repository.findAllByBillTypeAndSystemIdIn(BillType.F2_BILL, List.of(2L))).thenReturn(List.of(stored));
        when(repository.findAllByBillTypeAndCancelledBillFullIdIsNotNullOrderBySystemIdAsc(BillType.F2_BILL))
                .thenReturn(List.of(stored));

        assertThat(filterOriginalAndStorno()).singleElement()
                .extracting(storno -> storno.cancelledBill().fullBillId()).isEqualTo("150/1/1");
        verify(eposlovanjeClient, never()).getDocument(anyLong());
    }

    @Test
    void filterStillListsBillsWhenADocumentCannotBeRead() {
        when(eposlovanjeClient.getDocument(2L)).thenThrow(new IllegalStateException("unavailable"));

        assertThat(filterOriginalAndStorno()).extracting(BillResponse::fullBillId)
                .containsExactly("150/1/1", "152/1/1");
    }

    private List<BillResponse> filterOriginalAndStorno() {
        ReflectionTestUtils.setField(billCancellationLinker, "repository", repository);
        when(paymentReferenceMatcher.markPaidByBillSystemId(any())).thenAnswer(i -> i.getArgument(0));
        DocumentStatusResponse original = mock(DocumentStatusResponse.class);
        when(original.id()).thenReturn(1L);
        when(original.documentId()).thenReturn("150/1/1");
        when(original.issuedOn()).thenReturn("2026-12-28T08:00:00");
        when(original.amount()).thenReturn(125.0);
        DocumentStatusResponse storno = eposlovanjeClient.getOutgoingDocuments(null).getFirst();
        when(eposlovanjeClient.getOutgoingDocuments(any())).thenReturn(List.of(original, storno));
        return f2OutgoingStrategy.getBillsFilter(new BillSearchParams(null, null));
    }

    private void stubStornoDocument(String note) {
        UblInvoice invoice = originalInvoice();
        invoice.setInvoiceTypeCode("384");
        invoice.getLegalMonetaryTotal().getTaxInclusiveAmount().setValue("-125.00");
        invoice.getPaymentMeans().setInstructionNote(note);
        String xml = ublXmlService.generateXml(invoice);
        DocumentGetResponse document = mock(DocumentGetResponse.class);
        when(document.document()).thenReturn(xml);
        when(eposlovanjeClient.getDocument(2L)).thenReturn(document);
    }

    @SuppressWarnings("unchecked")
    private BillEntity syncedBill() {
        ArgumentCaptor<List<BillEntity>> saved = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(1);
        return saved.getValue().getFirst();
    }

    @Test
    void readsTheCancelledBillFromTheNoteOfOlderStornos() {
        UblInvoice storno = originalInvoice();
        storno.setInvoiceTypeCode("384");
        storno.getLegalMonetaryTotal().getTaxInclusiveAmount().setValue("-125.00");
        storno.getPaymentMeans().setInstructionNote("storno rčn. 150/1/1.");

        assertThat(BillCancellationLinker.cancelledBillId(storno)).isEqualTo("150/1/1");
        assertThat(BillCancellationLinker.cancelledBillId(originalInvoice())).isNull();
    }

    @Test
    void nestsTheCancelledBillButNotTheSameNumberFromAnotherYear() {
        BillEntity storno = BillEntity.builder().systemId(2L).fullBillId("152/1/1").cancelledBillFullId("150/1/1")
                .billDate(LocalDateTime.of(2026, 12, 28, 8, 0)).build();
        when(repository.findAllByBillTypeAndCancelledBillFullIdIsNotNullOrderBySystemIdAsc(BillType.F2_BILL))
                .thenReturn(List.of(storno));

        List<BillResponse> linked = new BillCancellationLinker(repository).link(List.of(
                response("150/1/1", 2026), response("152/1/1", 2026), response("150/1/1", 2025)), BillType.F2_BILL);

        assertThat(linked).extracting(BillResponse::fullBillId).containsExactly("152/1/1", "150/1/1");
        assertThat(linked.getFirst().cancelsBillId()).isEqualTo("150/1/1");
        assertThat(linked.getFirst().cancelledBill().fullBillId()).isEqualTo("150/1/1");
        assertThat(linked.getFirst().cancelledBill().billDate().getYear()).isEqualTo(2026);
        assertThat(linked.getFirst().cancelledBill().cancelledByBillId()).isEqualTo("152/1/1");
        assertThat(linked.getLast().billDate().getYear()).isEqualTo(2025);
        assertThat(linked.getLast().cancelledByBillId()).isNull();

        // Without the storno in the list there is nothing to nest under, so the bill must not disappear.
        List<BillResponse> withoutStorno = new BillCancellationLinker(repository)
                .link(List.of(response("150/1/1", 2026)), BillType.F2_BILL);
        assertThat(withoutStorno).singleElement()
                .extracting(BillResponse::cancelledByBillId).isEqualTo("152/1/1");
    }

    private static BillResponse response(String fullBillId, int year) {
        return BillResponse.builder().fullBillId(fullBillId).billDate(LocalDateTime.of(year, 12, 28, 8, 0))
                .totalAmount(BigDecimal.TEN).build();
    }

    private static UblInvoice originalInvoice() {
        return UblInvoice.builder()
                .id("150/1/1").issueDate("2026-12-28").issueTime("08:00:00").dueDate("2027-01-12")
                .invoiceTypeCode("380").documentCurrencyCode("EUR")
                .orderReference(UblOrderReference.builder().id("N-1").build())
                .accountingCustomerParty(UblAccountingCustomerParty.builder().party(UblParty.builder()
                        .partyName(UblPartyName.builder().name("Buyer").build()).build()).build())
                .paymentMeans(UblPaymentMeans.builder().paymentMeansCode("30").instructionNote("račun 150/1/1")
                        .paymentId("HR00 150-1-1").build())
                .taxTotal(UblTaxTotal.builder().taxAmount(eur("25.00")).taxSubtotals(List.of(UblTaxSubtotal.builder()
                        .taxableAmount(eur("100.00")).taxAmount(eur("25.00"))
                        .taxCategory(UblTaxCategory.builder().id("S").percent("25.0").taxScheme(UblTaxScheme.vat()).build())
                        .build())).build())
                .legalMonetaryTotal(UblLegalMonetaryTotal.builder().taxInclusiveAmount(eur("125.00")).build())
                .invoiceLines(List.of(UblInvoiceLine.builder().id("1").lineExtensionAmount(eur("100.00"))
                        .item(UblItem.builder().name("Item").description("Desc").build()).build()))
                .build();
    }

    private static UblAmount eur(String value) {
        return UblAmount.builder().currencyId("EUR").value(value).build();
    }
}
