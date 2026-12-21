package microbank.fraud_service.ml;

import microbank.common.tracing.CorrelationIdClientInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * Optional adapter for an external ML scoring sidecar (e.g., Python FastAPI / ONNX model server).
 * Returns empty if unconfigured or unreachable so scoring gracefully falls back to MlFraudModel.
 */
@Component
public class ExternalMlClient {
    private final String endpoint;
    private final RestClient restClient;

    @Autowired
    public ExternalMlClient(
            @Value("${microbank.fraud.external-ml-endpoint:}") String endpoint,
            RestClient.Builder restClientBuilder) {
        this.endpoint = endpoint == null ? "" : endpoint.trim();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(1));
        factory.setReadTimeout(Duration.ofSeconds(2));
        this.restClient = restClientBuilder.clone()
                .requestFactory(factory)
                .requestInterceptor(new CorrelationIdClientInterceptor())
                .build();
    }

    public ExternalMlClient(String endpoint) {
        this(endpoint, RestClient.builder());
    }

    @SuppressWarnings("unchecked")
    public Optional<Double> score(FraudFeatures features) {
        if (endpoint.isEmpty()) return Optional.empty();
        try {
            Map<String, Object> body = restClient.post()
                    .uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(features.asMap())
                    .retrieve()
                    .body(Map.class);
            if (body != null && body.get("probability") instanceof Number num) {
                double p = num.doubleValue();
                if (p >= 0.0 && p <= 1.0) return Optional.of(p);
            }
        } catch (Exception ignored) {
            // Fall back cleanly to embedded logistic model
        }
        return Optional.empty();
    }
}
