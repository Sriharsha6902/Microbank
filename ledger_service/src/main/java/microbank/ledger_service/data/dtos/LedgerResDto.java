package microbank.ledger_service.data.dtos;

import microbank.ledger_service.data.enums.EntryType;

import java.math.BigDecimal;
import java.time.Instant;

public record LedgerResDto(
        String ledgerEntryId,
        String accountId,
        String transactionId,
        EntryType entryType,
        BigDecimal amount,
        String description,
        Instant entryAt
) {
}
