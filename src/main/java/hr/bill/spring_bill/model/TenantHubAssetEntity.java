package hr.bill.spring_bill.model;

import hr.bill.spring_bill.model.enums.HubAssetType;
import hr.bill.spring_bill.model.superclass.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

/** One of the tenant's hub-bill templates/images; the file itself lives in S3 under {@code path}. */
@Entity
@Table(name = "tenant_hub_asset")
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class TenantHubAssetEntity extends TenantScopedEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "asset_type", nullable = false, updatable = false)
    private HubAssetType assetType;

    /** S3 object key; a fresh one per upload, so hub-bill can cache by it. */
    @Column(name = "path", nullable = false)
    private String path;
}
