package microbank.loan_analytics_service.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record LoanApplyRequest(
        @NotBlank String accountId,
        @NotNull @DecimalMin("1.00") BigDecimal principalAmount,
        @NotNull @DecimalMin("0.00") BigDecimal annualInterestRate,
        @Min(1) int tenureMonths
) {
}
