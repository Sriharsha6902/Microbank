package microbank.transaction_service.client;

import java.math.BigDecimal;

public interface AccountServiceClient {
    void debit(String accountId, BigDecimal amount, String referenceId, String description);
    void credit(String accountId, BigDecimal amount, String referenceId, String description);
    String fetchAccountEmail(String accountId);
}
