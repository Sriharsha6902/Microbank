package microbank.fraud_service.repository;

import microbank.fraud_service.entity.FraudAlertEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FraudAlertRepo extends JpaRepository<FraudAlertEntity, String> {
    List<FraudAlertEntity> findByFlaggedTrueOrderByOccurredAtDesc();
    Page<FraudAlertEntity> findByFlaggedTrueOrderByOccurredAtDesc(Pageable pageable);
}
