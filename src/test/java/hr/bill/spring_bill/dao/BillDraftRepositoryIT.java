package hr.bill.spring_bill.dao;

import hr.bill.spring_bill.config.tenant.TenantContext;
import hr.bill.spring_bill.config.tenant.TenantIdentifierResolver;
import hr.bill.spring_bill.dto.eposlovanje.enums.VatCategory;
import hr.bill.spring_bill.model.BillDraftEntity;
import hr.bill.spring_bill.model.BillDraftItemEntity;
import hr.bill.spring_bill.model.enums.BillType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercises the bill draft mapping against a real, migrated Postgres. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@ActiveProfiles("test")
@Import(TenantIdentifierResolver.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BillDraftRepositoryIT {

    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final UUID OTHER_TENANT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18.4");

    @Autowired
    private BillDraftRepository billDraftRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private TenantContext.Scope tenantScope;

    @BeforeEach
    void bindTenant() {
        tenantScope = TenantContext.bind(TENANT_ID);
    }

    @AfterEach
    void cleanUp() {
        billDraftRepository.deleteAll();
        tenantScope.close();
    }

    @Test
    void draftIsStoredWithItsItemsForItsTenant() {
        UUID id = saveDraft();

        transactionTemplate.executeWithoutResult(status -> {
            BillDraftEntity draft = billDraftRepository.findById(id).orElseThrow();
            assertThat(draft.getBillType()).isEqualTo(BillType.F2_BILL);
            assertThat(draft.getFullBillId()).isEqualTo("140/1/1");
            assertThat(draft.getClientCity()).isEqualTo("Sesvete");
            assertThat(draft.getVatCategory()).isEqualTo(VatCategory.Pdv25);
            assertThat(draft.getBillDate()).isEqualTo(LocalDate.of(2026, 12, 30));
            assertThat(draft.getBillTime()).isEqualTo(LocalTime.of(11, 0));
            assertThat(draft.getDueDate()).isEqualTo(LocalDate.of(2027, 1, 15));
            assertThat(draft.getItems()).extracting(BillDraftItemEntity::getName).containsExactly("first", "second");
        });
        TenantContext.runAs(OTHER_TENANT_ID, () -> assertThat(billDraftRepository.findAll()).isEmpty());
    }

    @Test
    void itemsCanBeReorderedAndRemoved() {
        UUID id = saveDraft();

        transactionTemplate.executeWithoutResult(status ->
                Collections.reverse(billDraftRepository.findById(id).orElseThrow().getItems()));
        assertThat(itemNames(id)).containsExactly("second", "first");

        transactionTemplate.executeWithoutResult(status ->
                billDraftRepository.findById(id).orElseThrow().getItems().removeFirst());
        assertThat(itemNames(id)).containsExactly("first");
    }

    @Test
    void deletingADraftDeletesItsItems() {
        UUID id = saveDraft();

        billDraftRepository.deleteById(id);

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM bill_draft_item", Long.class)).isZero();
    }

    private List<String> itemNames(UUID id) {
        return transactionTemplate.execute(status -> billDraftRepository.findById(id).orElseThrow().getItems().stream()
                .map(BillDraftItemEntity::getName).toList());
    }

    private UUID saveDraft() {
        return billDraftRepository.save(BillDraftEntity.builder().billType(BillType.F2_BILL).fullBillId("140/1/1").clientOib("73660371074").clientName("Client")
                .clientAddress("Savska cesta 84").clientCity("Sesvete").clientPostalCode("10360").orderNumber("P-1-100")
                .vatCategory(VatCategory.Pdv25).billDate(LocalDate.of(2026, 12, 30)).billTime(LocalTime.of(11, 0))
                .dueDate(LocalDate.of(2027, 1, 15))
                .items(new ArrayList<>(List.of(item("first"), item("second")))).build()).getId();
    }

    private static BillDraftItemEntity item(String name) {
        return BillDraftItemEntity.builder().name(name).description(name).baseAmount(BigDecimal.TEN).build();
    }
}
