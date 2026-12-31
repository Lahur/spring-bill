package hr.bill.spring_bill.model;

import hr.bill.spring_bill.model.enums.BillDocumentStatus;
import hr.bill.spring_bill.model.enums.BillType;
import hr.bill.spring_bill.model.superclass.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

/**
 * One status change of an already stored bill. Rows are written by the {@code trg_bill_status_change}
 * database trigger, not by the application, and purged by {@code BillStatusChangeCleanupScheduler}.
 */
@Entity
@Table(name = "bill_status_change")
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class BillStatusChangeEntity extends TenantScopedEntity {

    @Column(name = "system_id", nullable = false)
    private Long systemId;

    @Enumerated(EnumType.STRING)
    @Column(name = "bill_type", nullable = false, length = 50)
    private BillType billType;

    @Column(name = "full_bill_id", nullable = false)
    private String fullBillId;

    @Builder.Default
    @Column(name = "client_name", nullable = false)
    private String clientName = "N/A";

    /** Null when the bill had no status yet. */
    @Enumerated(EnumType.STRING)
    @Column(name = "old_status", length = 50)
    private BillDocumentStatus oldStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status", length = 50)
    private BillDocumentStatus newStatus;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;
}
