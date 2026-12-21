package microbank.ledger_service.data.dtos;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import microbank.ledger_service.data.enums.EntryType;

import java.math.BigDecimal;

public record LedgerReqDto(
        @NotBlank String accountId,
        @NotBlank String transactionId,
        @NotNull EntryType entryType,
        @NotNull @DecimalMin("0.0001") BigDecimal amount,
        @NotBlank String description,
        String email
) {
}
