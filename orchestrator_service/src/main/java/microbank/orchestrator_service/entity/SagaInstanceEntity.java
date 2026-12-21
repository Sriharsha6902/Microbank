package microbank.orchestrator_service.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import microbank.orchestrator_service.dto.SagaStatus;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "saga_instances")
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class SagaInstanceEntity {
    @Id
    @Column(name = "saga_id", length = 64)
    private String sagaId;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "from_account_id", nullable = false, length = 64)
    private String fromAccountId;

    @Column(name = "to_account_id", nullable = false, length = 64)
    private String toAccountId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private SagaStatus status;

    @Column(name = "steps_log", nullable = false, columnDefinition = "TEXT")
    private String stepsLog;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
