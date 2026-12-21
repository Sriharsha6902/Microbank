package microbank.loan_analytics_service.dto;

import microbank.loan_analytics_service.enums.LoanStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record LoanResponse(
        String loanId,
        String accountId,
        BigDecimal principalAmount,
        BigDecimal outstandingBalance,
        BigDecimal annualInterestRate,
        int tenureMonths,
        BigDecimal monthlyEmi,
        LoanStatus status,
        Instant createdAt,
        Instant updatedAt
) {
}
