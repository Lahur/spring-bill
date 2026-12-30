package hr.bill.spring_bill.dao;

import hr.bill.spring_bill.model.BillDraftEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BillDraftRepository extends JpaRepository<BillDraftEntity, UUID> {

    /** All drafts with their items, newest bill first. */
    @EntityGraph(attributePaths = "items")
    List<BillDraftEntity> findAllByOrderByBillDateDescBillTimeDesc();

    @EntityGraph(attributePaths = "items")
    Optional<BillDraftEntity> findWithItemsById(UUID id);
}
