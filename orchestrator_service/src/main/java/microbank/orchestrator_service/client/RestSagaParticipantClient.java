package microbank.orchestrator_service.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.Map;

@Component
public class RestSagaParticipantClient implements SagaParticipantClient {
    private final RestClient accountClient;

    public RestSagaParticipantClient(@Value("${microbank.services.account-url:http://localhost:8081}") String accountUrl) {
        this.accountClient = RestClient.builder().baseUrl(accountUrl).build();
    }

    @Override
    public void verifyAccount(String accountId) {
        accountClient.get().uri("/account/{id}", accountId).retrieve().toBodilessEntity();
    }

    @Override
    public void debitAccount(String accountId, BigDecimal amount, String referenceId, String description) {
        accountClient.post()
                .uri("/account/{id}/debit", accountId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amount, "referenceId", referenceId, "description", description == null ? "" : description))
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public void creditAccount(String accountId, BigDecimal amount, String referenceId, String description) {
        accountClient.post()
                .uri("/account/{id}/credit", accountId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amount, "referenceId", referenceId, "description", description == null ? "" : description))
                .retrieve()
                .toBodilessEntity();
    }
}
