package microbank.common.events;

import java.math.BigDecimal;
import java.time.Instant;

public record LedgerEvent(
        String eventId,
        String ledgerEntryId,
        String transactionId,
        String accountId,
        String entryType,
        BigDecimal amount,
        String description,
        String email,
        Instant occurredAt
) {
}
