package microbank.loan_analytics_service.client;

import java.math.BigDecimal;

public interface LoanAccountClient {
    void credit(String accountId, BigDecimal amount, String referenceId, String description);
    void debit(String accountId, BigDecimal amount, String referenceId, String description);
    String fetchEmail(String accountId);
}
