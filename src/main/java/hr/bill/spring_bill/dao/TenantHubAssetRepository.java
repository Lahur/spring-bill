package hr.bill.spring_bill.dao;

import hr.bill.spring_bill.model.TenantHubAssetEntity;
import hr.bill.spring_bill.model.enums.HubAssetType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantHubAssetRepository extends JpaRepository<TenantHubAssetEntity, UUID> {

    Optional<TenantHubAssetEntity> findByAssetType(HubAssetType assetType);

    List<TenantHubAssetEntity> findAllByOrderByAssetType();

    List<TenantHubAssetEntity> findAllByAssetTypeIn(Collection<HubAssetType> assetTypes);
}
