package microbank.common.events;

import java.math.BigDecimal;
import java.time.Instant;

public record FraudAlertEvent(
        String eventId,
        String transactionId,
        String fromAccountId,
        String toAccountId,
        BigDecimal amount,
        int riskScore,
        String reason,
        boolean flagged,
        Instant occurredAt
) {
}
