package microbank.orchestrator_service.repository;

import microbank.orchestrator_service.entity.SagaInstanceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SagaInstanceRepo extends JpaRepository<SagaInstanceEntity, String> {
    Optional<SagaInstanceEntity> findByIdempotencyKey(String idempotencyKey);
}
