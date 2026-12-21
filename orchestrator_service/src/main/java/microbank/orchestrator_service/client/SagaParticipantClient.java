package microbank.orchestrator_service.client;

import java.math.BigDecimal;

public interface SagaParticipantClient {
    void verifyAccount(String accountId);
    void debitAccount(String accountId, BigDecimal amount, String referenceId, String description);
    void creditAccount(String accountId, BigDecimal amount, String referenceId, String description);
}
