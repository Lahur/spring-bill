package hr.bill.spring_bill.web;

import hr.bill.spring_bill.dao.BillDraftRepository;
import hr.bill.spring_bill.dto.web.bill.BillResponse;
import hr.bill.spring_bill.dto.web.bill.b2b.F2BillRequest;
import hr.bill.spring_bill.dto.web.bill.b2b.ReportBillRequest;
import hr.bill.spring_bill.dto.web.bill.b2c.F1BillRequest;
import hr.bill.spring_bill.service.BillDraftService;
import hr.bill.spring_bill.service.document.F1OutgoingStrategy;
import hr.bill.spring_bill.service.document.F2OutgoingStrategy;
import hr.bill.spring_bill.service.document.F2ReportStrategy;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Every kind of bill deletes the draft it was created from, but only once the bill exists. */
class BillFromDraftTest {

    private static final UUID DRAFT_ID = UUID.randomUUID();

    private final F1OutgoingStrategy f1 = mock(F1OutgoingStrategy.class);
    private final F2OutgoingStrategy f2 = mock(F2OutgoingStrategy.class);
    private final F2ReportStrategy f2Report = mock(F2ReportStrategy.class);
    private final BillDraftRepository drafts = mock(BillDraftRepository.class);
    private final BillDraftService draftService = new BillDraftService(drafts, null, null);
    private final BillResponse bill = BillResponse.builder().build();

    @ParameterizedTest
    @ValueSource(strings = {"F1", "F2", "F2_REPORT"})
    void draftIsDeletedAfterItsBillIsCreated(String type) {
        billCreationReturns();
        assertThat(create(type).apply(DRAFT_ID)).isSameAs(bill);
        verify(drafts).deleteById(DRAFT_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"F1", "F2", "F2_REPORT"})
    void draftIsKeptWhenTheBillFails(String type) {
        IllegalStateException failure = new IllegalStateException("not created");
        when(f1.createBill(any())).thenThrow(failure);
        when(f2.createBill(any())).thenThrow(failure);
        when(f2Report.createBill(any())).thenThrow(failure);
        assertThatThrownBy(() -> create(type).apply(DRAFT_ID)).isSameAs(failure);
        verifyNoInteractions(drafts);
    }

    @ParameterizedTest
    @ValueSource(strings = {"F1", "F2", "F2_REPORT"})
    void createdBillIsReturnedEvenIfTheDraftCannotBeDeleted(String type) {
        billCreationReturns();
        doThrow(new IllegalStateException("database is down")).when(drafts).deleteById(DRAFT_ID);
        assertThat(create(type).apply(DRAFT_ID)).isSameAs(bill);
    }

    @ParameterizedTest
    @ValueSource(strings = {"F1", "F2", "F2_REPORT"})
    void billWithoutADraftDeletesNothing(String type) {
        billCreationReturns();
        assertThat(create(type).apply(null)).isSameAs(bill);
        verifyNoInteractions(drafts);
    }

    private void billCreationReturns() {
        when(f1.createBill(any())).thenReturn(bill);
        when(f2.createBill(any())).thenReturn(bill);
        when(f2Report.createBill(any())).thenReturn(bill);
    }

    private Function<UUID, BillResponse> create(String type) {
        return switch (type) {
            case "F1" -> id -> new F1BillController(f1, draftService).createBill(F1BillRequest.builder().draftId(id).build());
            case "F2" -> id -> new F2BillController(f2, draftService).createBill(F2BillRequest.builder().draftId(id).build(), null);
            default -> id -> new F2ReportBillController(f2Report, draftService)
                    .createBill(ReportBillRequest.builder().draftId(id).build(), null);
        };
    }
}
