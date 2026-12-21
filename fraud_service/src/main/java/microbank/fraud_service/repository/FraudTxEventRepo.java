package microbank.fraud_service.repository;

import microbank.fraud_service.entity.FraudTxEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface FraudTxEventRepo extends JpaRepository<FraudTxEventEntity, String> {
    List<FraudTxEventEntity> findByFromAccountIdAndOccurredAtAfter(String fromAccountId, Instant after);
    long countByFromAccountIdAndToAccountId(String fromAccountId, String toAccountId);
    void deleteByOccurredAtBefore(Instant before);
}
