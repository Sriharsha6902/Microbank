package microbank.transaction_service.client;

import microbank.common.security.InternalAuthSigner;
import microbank.common.tracing.CorrelationIdClientInterceptor;
import microbank.common.tracing.TraceHeaders;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

@Component
public class RestClientAccountServiceClient implements AccountServiceClient {

    private final RestClient restClient;
    private final InternalAuthSigner signer;

    @Autowired
    public RestClientAccountServiceClient(
            @Value("${microbank.services.account-url:http://localhost:8081}") String accountUrl,
            @Value("${microbank.internal-auth.secret:" + InternalAuthSigner.DEV_SECRET + "}") String internalSecret,
            RestClient.Builder restClientBuilder) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(2))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = restClientBuilder.clone()
                .baseUrl(accountUrl)
                .requestFactory(factory)
                .requestInterceptor(new CorrelationIdClientInterceptor())
                .build();
        this.signer = new InternalAuthSigner(internalSecret);
    }

    public RestClientAccountServiceClient(String accountUrl, String internalSecret) {
        this(accountUrl, internalSecret, RestClient.builder());
    }

    @Override
    public void debit(String accountId, BigDecimal amount, String referenceId, String description) {
        restClient.post()
                .uri("/account/{id}/debit", accountId)
                .header(TraceHeaders.INTERNAL_AUTH, serviceToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amount, "referenceId", referenceId, "description", description == null ? "" : description))
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public void credit(String accountId, BigDecimal amount, String referenceId, String description) {
        restClient.post()
                .uri("/account/{id}/credit", accountId)
                .header(TraceHeaders.INTERNAL_AUTH, serviceToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amount, "referenceId", referenceId, "description", description == null ? "" : description))
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    @SuppressWarnings("unchecked")
    public String transfer(String fromAccountId, String toAccountId, BigDecimal amount, String referenceId, String description) {
        Map<String, Object> body = restClient.post()
                .uri("/account/transfer")
                .header(TraceHeaders.INTERNAL_AUTH, serviceToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "fromAccountId", fromAccountId,
                        "toAccountId", toAccountId,
                        "amount", amount,
                        "referenceId", referenceId,
                        "description", description == null ? "" : description
                ))
                .retrieve()
                .body(Map.class);
        return body == null ? null : (String) body.get("fromEmail");
    }

    @Override
    @SuppressWarnings("unchecked")
    public String fetchAccountEmail(String accountId) {
        if (accountId == null || accountId.isBlank()) return null;
        try {
            Map<String, Object> body = restClient.get()
                    .uri("/account/{id}", accountId)
                    .header(TraceHeaders.INTERNAL_AUTH, serviceToken())
                    .retrieve()
                    .body(Map.class);
            return body == null ? null : (String) body.get("email");
        } catch (Exception ex) {
            return null;
        }
    }

    private String serviceToken() {
        return signer.sign("transaction-service", "ROLE_INTERNAL_SERVICE", "transaction-service");
    }
}
