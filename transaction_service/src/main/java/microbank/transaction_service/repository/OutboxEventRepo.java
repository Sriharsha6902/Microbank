package microbank.transaction_service.repository;

import microbank.transaction_service.entity.OutboxEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface OutboxEventRepo extends JpaRepository<OutboxEventEntity, String> {
    @Query(value = "SELECT * FROM outbox_events WHERE published = FALSE ORDER BY created_at ASC LIMIT :limit FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<OutboxEventEntity> claimPendingBatch(@Param("limit") int limit);
}
