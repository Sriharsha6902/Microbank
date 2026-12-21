package microbank.common.events;

import java.math.BigDecimal;
import java.time.Instant;

public record TransactionCompletedEvent(
        String eventId,
        String transactionId,
        String transactionCode,
        String transactionType,
        String status,
        String fromAccountId,
        String toAccountId,
        BigDecimal amount,
        String description,
        String email,
        Instant occurredAt
) {
}
