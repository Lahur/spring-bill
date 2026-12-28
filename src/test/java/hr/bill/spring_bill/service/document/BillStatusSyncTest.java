package hr.bill.spring_bill.service.document;

import hr.bill.spring_bill.clients.eposlovanje.EposlovanjeClient;
import hr.bill.spring_bill.clients.eposlovanje.params.DocumentListParams;
import hr.bill.spring_bill.clients.f1_web.F1WebClient;
import hr.bill.spring_bill.dao.BillRepository;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.common.DocumentStatus;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.response.DocumentStatusResponse;
import hr.bill.spring_bill.dto.eposlovanje.f1_web.response.ReceiptDto;
import hr.bill.spring_bill.dto.eposlovanje.f1_web.response.ReceiptListResultDto;
import hr.bill.spring_bill.dto.eposlovanje.f1_web.response.ReceiptSummaryDto;
import hr.bill.spring_bill.mapper.BillEntityMapper;
import hr.bill.spring_bill.model.BillEntity;
import hr.bill.spring_bill.model.enums.BillDocumentStatus;
import hr.bill.spring_bill.model.enums.BillType;
import hr.bill.spring_bill.service.CroatianTimeZone;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The remote side reports one stored bill as delivered, with a status that changed yesterday. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BillStatusSyncTest {

    private static final LocalDateTime CHANGED_ON =
            LocalDate.now(CroatianTimeZone.ZONE).minusDays(1).atTime(10, 0);

    @Mock
    private EposlovanjeClient eposlovanjeClient;

    @Mock
    private BillRepository repository;

    @Mock
    private BankStatementPaymentSync bankStatementPaymentSync;

    @Mock
    private DocumentStatusResponse document;

    @Spy
    private BillEntityMapper billEntityMapper = Mappers.getMapper(BillEntityMapper.class);

    @InjectMocks
    private F2OutgoingStrategy f2OutgoingStrategy;

    @InjectMocks
    private IngoingStrategy ingoingStrategy;

    @Mock
    private F1WebClient f1WebClient;

    @InjectMocks
    private F1OutgoingStrategy f1OutgoingStrategy;

    @BeforeEach
    void stubRemoteDocuments() {
        when(document.id()).thenReturn(1L);
        when(document.documentId()).thenReturn("140/1/1");
        when(document.issuedOn()).thenReturn("2026-12-26T10:00:00");
        when(document.amount()).thenReturn(100.0);
        when(document.status()).thenReturn(DocumentStatus.Isporucen);
        when(eposlovanjeClient.getOutgoingDocuments(any())).thenAnswer(i -> changedSince(i.getArgument(0), document));
        when(eposlovanjeClient.getIncomingDocuments(any())).thenAnswer(i -> changedSince(i.getArgument(0), document));
    }

    private static List<DocumentStatusResponse> changedSince(DocumentListParams params, DocumentStatusResponse document) {
        return params.getModifiedFrom() != null && !LocalDateTime.parse(params.getModifiedFrom()).isAfter(CHANGED_ON)
                ? List.of(document) : List.of();
    }

    @Test
    void f2SyncPicksUpStatusesChangedYesterday() {
        BillEntity bill = stored(BillType.F2_BILL, BillDocumentStatus.NaSlanju);

        f2OutgoingStrategy.sync();

        assertThat(bill.getDocumentStatus()).isEqualTo(BillDocumentStatus.Isporucen);
    }

    @Test
    void ingoingSyncPicksUpStatusesChangedYesterday() {
        BillEntity bill = stored(BillType.INGOING_BILL, BillDocumentStatus.Poslan);

        ingoingStrategy.sync();

        assertThat(bill.getDocumentStatus()).isEqualTo(BillDocumentStatus.Isporucen);
    }

    @Test
    void f2SyncKeepsBillsPaidByBankStatement() {
        BillEntity bill = stored(BillType.F2_BILL, BillDocumentStatus.PlacenUPotpunosti);

        f2OutgoingStrategy.sync();

        assertThat(bill.getDocumentStatus()).isEqualTo(BillDocumentStatus.PlacenUPotpunosti);
        assertThat(bill.getFullBillId()).isEqualTo("140/1/1");
    }

    @Test
    void f2FullRefreshKeepsBillsPaidByBankStatement() {
        doReturn(List.of(document)).when(eposlovanjeClient).getOutgoingDocuments(any());
        BillEntity bill = stored(BillType.F2_BILL, BillDocumentStatus.PlacenUPotpunosti);

        f2OutgoingStrategy.fullRefresh();

        assertThat(bill.getDocumentStatus()).isEqualTo(BillDocumentStatus.PlacenUPotpunosti);
        assertThat(bill.getFullBillId()).isEqualTo("140/1/1");
    }

    @Test
    void f1FullRefreshKeepsBillsPaidByBankStatement() {
        ReceiptSummaryDto summary = mock(ReceiptSummaryDto.class);
        ReceiptListResultDto page = mock(ReceiptListResultDto.class);
        ReceiptDto receipt = mock(ReceiptDto.class, RETURNS_DEEP_STUBS);
        when(page.items()).thenReturn(List.of(summary));
        when(f1WebClient.getReceipts(any())).thenReturn(page);
        when(f1WebClient.getReceipt(anyInt())).thenReturn(receipt);
        doReturn(1).when(receipt).id();
        when(receipt.formattedReceiptNumber()).thenReturn("140/1/1");
        when(receipt.issueDateTime()).thenReturn("2026-12-26T10:00:00");
        when(receipt.grandTotal()).thenReturn(100.0);
        BillEntity bill = stored(BillType.F1_BILL, BillDocumentStatus.PlacenUPotpunosti);

        f1OutgoingStrategy.fullRefresh();

        assertThat(bill.getDocumentStatus()).isEqualTo(BillDocumentStatus.PlacenUPotpunosti);
        assertThat(bill.getFullBillId()).isEqualTo("140/1/1");
    }

    private BillEntity stored(BillType type, BillDocumentStatus status) {
        BillEntity bill = BillEntity.builder().systemId(1L).billType(type).documentStatus(status)
                .billDate(LocalDateTime.of(2026, 12, 26, 10, 0)).build();
        when(repository.findBySystemIdAndBillType(1L, type)).thenReturn(Optional.of(bill));
        when(repository.findFirstByBillTypeOrderByBillDateDesc(type)).thenReturn(Optional.of(bill));
        return bill;
    }
}
