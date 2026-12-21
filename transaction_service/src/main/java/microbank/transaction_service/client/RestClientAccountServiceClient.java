package microbank.transaction_service.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.Map;

@Component
public class RestClientAccountServiceClient implements AccountServiceClient {

    private final RestClient restClient;

    public RestClientAccountServiceClient(@Value("${microbank.services.account-url:http://localhost:8081}") String accountUrl) {
        this.restClient = RestClient.builder().baseUrl(accountUrl).build();
    }

    @Override
    public void debit(String accountId, BigDecimal amount, String referenceId, String description) {
        restClient.post()
                .uri("/account/{id}/debit", accountId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amount, "referenceId", referenceId, "description", description == null ? "" : description))
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public void credit(String accountId, BigDecimal amount, String referenceId, String description) {
        restClient.post()
                .uri("/account/{id}/credit", accountId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amount, "referenceId", referenceId, "description", description == null ? "" : description))
                .retrieve()
                .toBodilessEntity();
    }
}
