package microbank.accountservice.dtos;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record TransferRequest(
        @NotBlank(message = "fromAccountId is required") String fromAccountId,
        @NotBlank(message = "toAccountId is required") String toAccountId,
        @NotNull(message = "amount is required") @DecimalMin(value = "0.0001", message = "amount must be positive") BigDecimal amount,
        @NotBlank(message = "referenceId is required") String referenceId,
        String description
) {
}
