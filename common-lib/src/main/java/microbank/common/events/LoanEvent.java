package microbank.common.events;

import java.math.BigDecimal;
import java.time.Instant;

public record LoanEvent(
        String eventId,
        String eventType,
        String loanId,
        String accountId,
        BigDecimal amount,
        String status,
        Instant occurredAt
) {
}
