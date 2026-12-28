package hr.bill.spring_bill.dao;

import hr.bill.spring_bill.model.BillStatusChangeEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface BillStatusChangeRepository extends JpaRepository<BillStatusChangeEntity, UUID> {

    List<BillStatusChangeEntity> findAllByOrderByChangedAtDesc();

    @Transactional
    @Modifying
    @Query("DELETE FROM BillStatusChangeEntity c WHERE c.changedAt < :cutoff")
    int deleteAllChangedBefore(@Param("cutoff") Instant cutoff);
}
