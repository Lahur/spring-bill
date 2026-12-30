package hr.bill.spring_bill.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import hr.bill.spring_bill.config.tenant.TenantContext;
import hr.bill.spring_bill.config.tenant.TenantIdentifierResolver;
import hr.bill.spring_bill.dao.BillDraftRepository;
import hr.bill.spring_bill.dto.eposlovanje.eposlovanje.response.AmsCheckResponse;
import hr.bill.spring_bill.mapper.BillDraftMapperImpl;
import hr.bill.spring_bill.model.BillDraftEntity;
import hr.bill.spring_bill.model.enums.BillType;
import hr.bill.spring_bill.service.BillDraftService;
import hr.bill.spring_bill.service.BusinessEntityService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Creates drafts through the controller against a real, migrated Postgres; only the AMS check is mocked. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@ActiveProfiles("test")
@Import({TenantIdentifierResolver.class, BillDraftController.class, BillDraftService.class, BillDraftMapperImpl.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BillDraftControllerIT {

    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final UUID OTHER_TENANT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static final String OIB = "73660371074";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18.4");

    @MockitoBean
    private BusinessEntityService businessEntityService;

    @Autowired
    private BillDraftController billDraftController;

    @Autowired
    private BillDraftRepository billDraftRepository;

    @Autowired
    private BillDraftService billDraftService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;

    private TenantContext.Scope tenantScope;

    @BeforeEach
    void setUp() {
        tenantScope = TenantContext.bind(TENANT_ID);
        mockMvc = MockMvcBuilders.standaloneSetup(billDraftController).build();
    }

    @AfterEach
    void cleanUp() {
        billDraftRepository.deleteAll();
        tenantScope.close();
    }

    @ParameterizedTest
    @CsvSource({
            "true,  false, F2_BILL",
            "true,  true,  F2_BILL",
            "false, false, F1_BILL",
            "false, true,  F2_REPORT",
            "false, ,      F1_BILL",
            ",      false, F1_BILL"
    })
    void billTypeIsDeterminedFromTheAmsCheck(Boolean publishedOnAms, Boolean report, BillType expected) throws Exception {
        amsReturns(publishedOnAms);
        ObjectNode draft = draft();
        draft.put("report", report);

        perform("/bill/draft", draft)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.billType").value(expected.name()));

        assertThat(billDraftRepository.findAll()).singleElement()
                .extracting(BillDraftEntity::getBillType).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"clientOib", "clientName", "clientAddress", "clientCity", "clientPostalCode", "fullBillId",
            "vatCategory", "billDate", "billTime", "dueDate", "items"})
    void requiredFieldsMustBePresent(String field) throws Exception {
        amsReturns(false);
        ObjectNode draft = draft();
        draft.remove(field);

        perform("/bill/draft", draft).andExpect(status().isBadRequest());
        perform("/bill/draft/review", draft).andExpect(status().isBadRequest());
    }

    @Test
    void orderNumberIsOptional() throws Exception {
        amsReturns(false);
        ObjectNode draft = draft();
        draft.remove("orderNumber");

        perform("/bill/draft/review", draft).andExpect(status().isOk());
        perform("/bill/draft", draft).andExpect(status().isCreated());

        assertThat(billDraftRepository.findAll()).singleElement()
                .extracting(BillDraftEntity::getOrderNumber).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"billItemName", "billItemDescription", "baseAmount"})
    void everyItemFieldIsRequired(String field) throws Exception {
        amsReturns(false);
        ObjectNode draft = draft();
        ((ObjectNode) draft.get("items").get(1)).remove(field);

        perform("/bill/draft", draft).andExpect(status().isBadRequest());
    }

    @Test
    void invalidValuesAreRejected() throws Exception {
        amsReturns(false);

        perform("/bill/draft", draft().put("clientOib", "12345678901")).andExpect(status().isBadRequest());
        perform("/bill/draft", draft().put("clientCity", " ")).andExpect(status().isBadRequest());
        ObjectNode withoutItems = draft();
        withoutItems.putArray("items");
        perform("/bill/draft", withoutItems).andExpect(status().isBadRequest());
    }

    @Test
    void returnsTheStoredDraft() throws Exception {
        amsReturns(true);

        perform("/bill/draft", draft())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.clientOib").value(OIB))
                .andExpect(jsonPath("$.clientName").value("PEVEX d.d."))
                .andExpect(jsonPath("$.clientAddress").value("Savska cesta 84"))
                .andExpect(jsonPath("$.clientCity").value("Sesvete"))
                .andExpect(jsonPath("$.clientPostalCode").value("10360"))
                .andExpect(jsonPath("$.fullBillId").value("140/1/1"))
                .andExpect(jsonPath("$.orderNumber").value("P-1-100"))
                .andExpect(jsonPath("$.vatCategory").value("Pdv25"))
                .andExpect(jsonPath("$.dueDate").exists())
                .andExpect(jsonPath("$.items[0].billItemName").value("first"))
                .andExpect(jsonPath("$.items[0].baseAmount").value(0.1))
                .andExpect(jsonPath("$.items[1].billItemName").value("second"));
    }

    @ParameterizedTest
    @CsvSource({
            // 25% of 0.10 is 0.025: F1 rounds each item up to 0.03, F2 rounds the sum
            "true,  false, F2_BILL,   0.05, 0.25",
            "false, true,  F2_REPORT, 0.05, 0.25",
            "false, false, F1_BILL,   0.06, 0.26"
    })
    void reviewsADraftWithoutSavingIt(boolean publishedOnAms, boolean report, BillType type, double tax, double total) throws Exception {
        amsReturns(publishedOnAms);

        perform("/bill/draft/review", draft().put("report", report))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.billType").value(type.name()))
                .andExpect(jsonPath("$.review.billNumber").value("140/1/1"))
                .andExpect(jsonPath("$.review.buyerName").value("PEVEX d.d."))
                .andExpect(jsonPath("$.review.buyerCity").value("Sesvete"))
                .andExpect(jsonPath("$.review.items[1].billItemName").value("second"))
                .andExpect(jsonPath("$.review.baseAmount").value(0.2))
                .andExpect(jsonPath("$.review.taxAmount").value(tax))
                .andExpect(jsonPath("$.review.totalAmount").value(total));

        assertThat(billDraftRepository.findAll()).isEmpty();
    }

    @Test
    void draftsCanBeListedAndFetched() throws Exception {
        amsReturns(false);
        perform("/bill/draft", draft().put("fullBillId", "older").put("billDate", "2026-12-01"));
        perform("/bill/draft", draft().put("fullBillId", "newer"));
        UUID older = billDraftRepository.findAll().stream()
                .filter(draft -> draft.getFullBillId().equals("older")).findFirst().orElseThrow().getId();

        mockMvc.perform(get("/bill/draft"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].fullBillId").value("newer"))
                .andExpect(jsonPath("$[0].baseAmount").isNumber())
                .andExpect(result -> {
                    JsonNode first = new ObjectMapper().readTree(result.getResponse().getContentAsString()).get(0);
                    assertThat(first.get("totalAmount").decimalValue())
                            .isEqualByComparingTo(first.get("baseAmount").decimalValue().add(first.get("taxAmount").decimalValue()))
                            .isGreaterThan(first.get("baseAmount").decimalValue());
                })
                .andExpect(jsonPath("$[1].items.length()").value(2))
                .andExpect(jsonPath("$[1].items[1].billItemName").value("second"));
        mockMvc.perform(get("/bill/draft/" + older))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullBillId").value("older"))
                .andExpect(jsonPath("$.items[0].billItemName").value("first"));
        mockMvc.perform(get("/bill/draft/" + UUID.randomUUID())).andExpect(status().isNotFound());

        TenantContext.runAs(OTHER_TENANT_ID, () -> {
            assertThat(billDraftRepository.findAllByOrderByBillDateDescBillTimeDesc()).isEmpty();
            assertThat(billDraftRepository.findWithItemsById(older)).isEmpty();
        });
    }

    @Test
    void usedDraftIsDeletedWithItsItemsButOnlyByItsTenant() throws Exception {
        amsReturns(false);
        perform("/bill/draft", draft());
        UUID id = billDraftRepository.findAll().getFirst().getId();

        TenantContext.runAs(OTHER_TENANT_ID, () -> billDraftService.deleteUsedDraft(id));
        assertThat(billDraftRepository.findAll()).hasSize(1);

        billDraftService.deleteUsedDraft(id);
        assertThat(billDraftRepository.findAll()).isEmpty();
        assertThat(jdbcTemplate.queryForObject("select count(*) from bill_draft_item", Integer.class)).isZero();
    }

    private ResultActions perform(String path, ObjectNode body) throws Exception {
        return mockMvc.perform(post(path).contentType(APPLICATION_JSON).content(body.toString()));
    }

    private static ObjectNode draft() throws Exception {
        return (ObjectNode) new ObjectMapper().readTree("""
                {"clientOib": "73660371074", "clientName": "PEVEX d.d.", "clientAddress": "Savska cesta 84",
                 "clientCity": "Sesvete", "clientPostalCode": "10360", "fullBillId": "140/1/1", "orderNumber": "P-1-100",
                 "vatCategory": "Pdv25", "billDate": "2026-12-30", "billTime": "11:00:00", "dueDate": "2027-01-15",
                 "items": [{"billItemName": "first", "billItemDescription": "d", "baseAmount": 0.10},
                           {"billItemName": "second", "billItemDescription": "d", "baseAmount": 0.10}]}""");
    }

    private void amsReturns(Boolean publishedOnAms) {
        when(businessEntityService.checkAmsByOib(OIB)).thenReturn(new AmsCheckResponse("9934", OIB, publishedOnAms, null));
    }
}
