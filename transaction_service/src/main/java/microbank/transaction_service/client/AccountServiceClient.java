package microbank.transaction_service.client;

import java.math.BigDecimal;

public interface AccountServiceClient {
    void debit(String accountId, BigDecimal amount, String referenceId, String description);
    void credit(String accountId, BigDecimal amount, String referenceId, String description);
    /**
     * Atomically debits and credits both accounts in a single account-service DB transaction.
     * Returns the source account email if available (may be null).
     */
    String transfer(String fromAccountId, String toAccountId, BigDecimal amount, String referenceId, String description);
    String fetchAccountEmail(String accountId);
}
