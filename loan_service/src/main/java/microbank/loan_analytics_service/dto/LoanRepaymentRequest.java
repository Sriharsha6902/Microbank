package microbank.loan_analytics_service.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record LoanRepaymentRequest(
        @NotNull @DecimalMin("0.0001") BigDecimal amount
) {
}
