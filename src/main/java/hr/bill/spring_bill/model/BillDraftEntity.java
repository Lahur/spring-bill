package hr.bill.spring_bill.model;

import hr.bill.spring_bill.dto.eposlovanje.enums.VatCategory;
import hr.bill.spring_bill.model.enums.BillType;
import hr.bill.spring_bill.model.superclass.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/** A bill that hasn't been issued yet. */
@Entity
@Table(name = "bill_draft")
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class BillDraftEntity extends TenantScopedEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "bill_type", nullable = false, length = 50)
    private BillType billType;

    @Column(name = "full_bill_id", nullable = false)
    private String fullBillId;

    @Column(name = "client_oib", nullable = false, length = 11)
    private String clientOib;

    @Column(name = "client_name", nullable = false)
    private String clientName;

    @Column(name = "client_address", nullable = false)
    private String clientAddress;

    @Column(name = "client_city", nullable = false)
    private String clientCity;

    @Column(name = "client_postal_code", nullable = false, length = 20)
    private String clientPostalCode;

    @Column(name = "order_number")
    private String orderNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "vat_category", nullable = false, length = 50)
    private VatCategory vatCategory;

    @Column(name = "bill_date", nullable = false)
    private LocalDate billDate;

    @Column(name = "bill_time", nullable = false)
    private LocalTime billTime;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    /** Saved and deleted with the draft; the list order is kept in {@code item_order}. */
    @Builder.Default
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "bill_draft_id", nullable = false)
    @OrderColumn(name = "item_order", nullable = false)
    private List<BillDraftItemEntity> items = new ArrayList<>();
}
