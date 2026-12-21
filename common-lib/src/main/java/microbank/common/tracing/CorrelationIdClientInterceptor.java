package microbank.common.tracing;

import org.slf4j.MDC;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/**
 * RestClient / RestTemplate interceptor that forwards X-Correlation-Id from MDC
 * onto outgoing service-to-service HTTP calls.
 */
public class CorrelationIdClientInterceptor implements ClientHttpRequestInterceptor {

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String correlationId = MDC.get(TraceHeaders.MDC_CORRELATION_ID);
        if (correlationId != null && !correlationId.isBlank()
                && !request.getHeaders().containsKey(TraceHeaders.CORRELATION_ID)) {
            request.getHeaders().set(TraceHeaders.CORRELATION_ID, correlationId);
        }
        return execution.execute(request, body);
    }
}
