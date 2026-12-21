package microbank.orchestrator_service.dto;

import java.math.BigDecimal;
import java.util.List;

public record SagaResponse(
        String sagaId,
        SagaStatus status,
        String fromAccountId,
        String toAccountId,
        BigDecimal amount,
        List<String> steps,
        String errorMessage
) {
}
