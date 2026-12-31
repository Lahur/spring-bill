package hr.bill.spring_bill.service;

import hr.bill.spring_bill.config.tenant.TenantContext;
import hr.bill.spring_bill.config.tenant.TenantIdentifierResolver;
import hr.bill.spring_bill.dao.BillRepository;
import hr.bill.spring_bill.dao.BillStatusChangeRepository;
import hr.bill.spring_bill.dto.web.dashboard.BillStatusChangeResponse;
import hr.bill.spring_bill.model.BillEntity;
import hr.bill.spring_bill.model.BillStatusChangeEntity;
import hr.bill.spring_bill.model.enums.BillDocumentStatus;
import hr.bill.spring_bill.model.enums.BillType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/** Exercises the bill_status_change trigger and its cleanup against a real, migrated Postgres. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@ActiveProfiles("test")
@Import({TenantIdentifierResolver.class, BillStatusChangeCleanupScheduler.class, DashboardService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BillStatusChangeIT {

    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final UUID OTHER_TENANT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18.4");

    @MockitoBean
    private TenantService tenantService;

    @Autowired
    private BillRepository billRepository;

    @Autowired
    private BillStatusChangeRepository statusChangeRepository;

    @Autowired
    private BillStatusChangeCleanupScheduler cleanupScheduler;

    @Autowired
    private DashboardService dashboardService;

    private TenantContext.Scope tenantScope;

    @BeforeEach
    void bindTenant() {
        tenantScope = TenantContext.bind(TENANT_ID);
    }

    @AfterEach
    void cleanUp() {
        billRepository.deleteAll();
        statusChangeRepository.deleteAll();
        tenantScope.close();
    }

    @Test
    void initialSaveIsNotRecorded() {
        saveBill(BillDocumentStatus.NaSlanju);

        assertThat(statusChangeRepository.findAll()).isEmpty();
    }

    @Test
    void updateWithoutStatusChangeIsNotRecorded() {
        BillEntity bill = saveBill(BillDocumentStatus.NaSlanju);

        bill.setSentCount(1);
        billRepository.save(bill);

        assertThat(statusChangeRepository.findAll()).isEmpty();
    }

    @Test
    void statusUpdateIsRecordedForTheBillsTenant() {
        BillEntity bill = saveBill(BillDocumentStatus.NaSlanju);

        bill.setDocumentStatus(BillDocumentStatus.Isporucen);
        billRepository.save(bill);

        assertThat(statusChangeRepository.findAll()).singleElement().satisfies(change -> {
            assertThat(change.getSystemId()).isEqualTo(bill.getSystemId());
            assertThat(change.getBillType()).isEqualTo(BillType.F2_BILL);
            assertThat(change.getFullBillId()).isEqualTo("140/1/1");
            assertThat(change.getClientName()).isEqualTo("Client");
            assertThat(change.getOldStatus()).isEqualTo(BillDocumentStatus.NaSlanju);
            assertThat(change.getNewStatus()).isEqualTo(BillDocumentStatus.Isporucen);
            assertThat(change.getChangedAt()).isBetween(
                    Instant.now().minus(Duration.ofMinutes(5)), Instant.now().plus(Duration.ofMinutes(5)));
        });
        TenantContext.runAs(OTHER_TENANT_ID, () -> assertThat(statusChangeRepository.findAll()).isEmpty());
    }

    @Test
    void firstStatusOfABillStoredWithoutOneIsRecorded() {
        BillEntity bill = saveBill(null);

        bill.setDocumentStatus(BillDocumentStatus.PlacenUPotpunosti);
        billRepository.save(bill);

        assertThat(statusChangeRepository.findAll()).singleElement()
                .satisfies(change -> assertThat(change.getOldStatus()).isNull());
    }

    @Test
    void cleanupDeletesOnlyChangesOlderThanTwoDays() {
        doAnswer(invocation -> {
            invocation.<Runnable>getArgument(1).run();
            return null;
        }).when(tenantService).forEachTenant(any(), any());
        saveChange(Duration.ofHours(49));
        UUID recent = saveChange(Duration.ofHours(47));

        cleanupScheduler.deleteExpired();

        assertThat(statusChangeRepository.findAll()).extracting(BillStatusChangeEntity::getId).containsExactly(recent);
    }

    @Test
    void dashboardListsChangesNewestFirst() {
        UUID older = saveChange(Duration.ofHours(5));
        UUID newer = saveChange(Duration.ofHours(1));

        assertThat(dashboardService.getStatusChanges()).extracting(BillStatusChangeResponse::id)
                .containsExactly(newer, older);
        assertThat(dashboardService.getStatusChanges()).extracting(BillStatusChangeResponse::clientName)
                .containsOnly("N/A");
    }

    private BillEntity saveBill(BillDocumentStatus status) {
        return billRepository.save(BillEntity.builder().systemId(1L).fullBillId("140/1/1").clientName("Client")
                .billDate(LocalDateTime.of(2026, 12, 26, 10, 0)).totalAmount(BigDecimal.TEN)
                .billType(BillType.F2_BILL).documentStatus(status).build());
    }

    private UUID saveChange(Duration age) {
        return statusChangeRepository.save(BillStatusChangeEntity.builder().systemId(1L).fullBillId("140/1/1")
                .billType(BillType.F2_BILL).newStatus(BillDocumentStatus.Isporucen)
                .changedAt(Instant.now().minus(age)).build()).getId();
    }
}
