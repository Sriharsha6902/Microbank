package microbank.accountservice.dtos;

import java.math.BigDecimal;

public record TransferResponse(
        String fromAccountId,
        String toAccountId,
        BigDecimal amount,
        BigDecimal fromBalance,
        BigDecimal toBalance,
        String fromEmail,
        String message,
        boolean alreadyProcessed,
        boolean success
) {
}
