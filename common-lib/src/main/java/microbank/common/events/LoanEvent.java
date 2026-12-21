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
        String email,
        Instant occurredAt
) {
    public LoanEvent(String eventId, String eventType, String loanId, String accountId,
                     BigDecimal amount, String status, Instant occurredAt) {
        this(eventId, eventType, loanId, accountId, amount, status, null, occurredAt);
    }
}
