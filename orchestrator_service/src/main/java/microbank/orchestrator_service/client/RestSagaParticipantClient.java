package microbank.orchestrator_service.client;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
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
import java.util.function.Supplier;

@Component
public class RestSagaParticipantClient implements SagaParticipantClient {
    private final RestClient accountClient;
    private final RestClient transactionClient;
    private final InternalAuthSigner signer;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    @Autowired
    public RestSagaParticipantClient(
            @Value("${microbank.services.account-url:http://localhost:8081}") String accountUrl,
            @Value("${microbank.services.transaction-url:http://localhost:8082}") String transactionUrl,
            @Value("${microbank.internal-auth.secret:" + InternalAuthSigner.DEV_SECRET + "}") String internalSecret,
            CircuitBreakerRegistry cbRegistry,
            RetryRegistry retryRegistry,
            RestClient.Builder restClientBuilder) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(2))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(5));
        CorrelationIdClientInterceptor corrInterceptor = new CorrelationIdClientInterceptor();
        this.accountClient = restClientBuilder.clone()
                .baseUrl(accountUrl)
                .requestFactory(factory)
                .requestInterceptor(corrInterceptor)
                .build();
        this.transactionClient = restClientBuilder.clone()
                .baseUrl(transactionUrl)
                .requestFactory(factory)
                .requestInterceptor(corrInterceptor)
                .build();
        this.signer = new InternalAuthSigner(internalSecret);
        this.circuitBreaker = cbRegistry.circuitBreaker("transferSaga");
        this.retry = retryRegistry.retry("transferSaga");
    }

    public RestSagaParticipantClient(
            String accountUrl,
            String transactionUrl,
            String internalSecret,
            CircuitBreakerRegistry cbRegistry,
            RetryRegistry retryRegistry) {
        this(accountUrl, transactionUrl, internalSecret, cbRegistry, retryRegistry, RestClient.builder());
    }

    @Override
    public void verifyAccount(String accountId) {
        executeResilient(() -> {
            accountClient.get()
                    .uri("/account/{id}", accountId)
                    .header(TraceHeaders.INTERNAL_AUTH, serviceToken())
                    .retrieve()
                    .toBodilessEntity();
            return null;
        });
    }

    @Override
    public void debitAccount(String accountId, BigDecimal amount, String referenceId, String description) {
        executeResilient(() -> {
            accountClient.post()
                    .uri("/account/{id}/debit", accountId)
                    .header(TraceHeaders.INTERNAL_AUTH, serviceToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("amount", amount, "referenceId", referenceId, "description", description == null ? "" : description))
                    .retrieve()
                    .toBodilessEntity();
            return null;
        });
    }

    @Override
    public void creditAccount(String accountId, BigDecimal amount, String referenceId, String description) {
        executeResilient(() -> {
            accountClient.post()
                    .uri("/account/{id}/credit", accountId)
                    .header(TraceHeaders.INTERNAL_AUTH, serviceToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("amount", amount, "referenceId", referenceId, "description", description == null ? "" : description))
                    .retrieve()
                    .toBodilessEntity();
            return null;
        });
    }

    @Override
    @SuppressWarnings("unchecked")
    public String fetchAccountEmail(String accountId) {
        try {
            Map<String, Object> body = accountClient.get()
                    .uri("/account/{id}", accountId)
                    .header(TraceHeaders.INTERNAL_AUTH, serviceToken())
                    .retrieve()
                    .body(Map.class);
            return body == null ? null : (String) body.get("email");
        } catch (Exception ex) {
            return null;
        }
    }

    @Override
    public void recordTransaction(String fromAccountId, String toAccountId, BigDecimal amount,
                                  String description, String idempotencyKey) {
        try {
            transactionClient.post()
                    .uri("/transaction/create")
                    .header(TraceHeaders.INTERNAL_AUTH, serviceToken())
                    .header("Idempotency-Key", idempotencyKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "fromAccountId", fromAccountId,
                            "toAccountId", toAccountId,
                            "amount", amount,
                            "transactionType", "TRANSFER",
                            "description", description == null ? "" : description,
                            "idempotencyKey", idempotencyKey
                    ))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            // Non-blocking audit history call; Saga outcome is already committed & emitted via outbox
        }
    }

    private <T> T executeResilient(Supplier<T> action) {
        Supplier<T> decorated = Retry.decorateSupplier(retry, CircuitBreaker.decorateSupplier(circuitBreaker, action));
        return decorated.get();
    }

    private String serviceToken() {
        return signer.sign("orchestrator-service", "ROLE_INTERNAL_SERVICE", "orchestrator-service");
    }
}
