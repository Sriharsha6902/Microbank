package microbank.ledger_service.repository;

import microbank.ledger_service.data.OutboxEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OutboxEventRepo extends JpaRepository<OutboxEventEntity, String> {
    List<OutboxEventEntity> findTop50ByPublishedFalseOrderByCreatedAtAsc();
}
