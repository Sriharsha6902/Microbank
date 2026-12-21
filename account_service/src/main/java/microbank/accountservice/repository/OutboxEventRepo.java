package microbank.accountservice.repository;

import microbank.accountservice.entity.OutboxEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OutboxEventRepo extends JpaRepository<OutboxEventEntity, String> {
    List<OutboxEventEntity> findTop50ByPublishedFalseOrderByCreatedAtAsc();
}
