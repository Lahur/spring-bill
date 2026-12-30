package hr.bill.spring_bill.model;

import hr.bill.spring_bill.model.superclass.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

/** Single item (line) of a {@link BillDraftEntity}. */
@Entity
@Table(name = "bill_draft_item")
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class BillDraftItemEntity extends TenantScopedEntity {

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description", nullable = false, length = 500)
    private String description;

    @Column(name = "base_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal baseAmount;
}
