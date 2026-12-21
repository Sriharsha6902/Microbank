package microbank.transaction_service;

import com.sun.net.httpserver.HttpServer;
import microbank.common.tracing.TraceHeaders;
import microbank.transaction_service.client.RestClientAccountServiceClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DownstreamTracingPropagationTest {

    @AfterEach
    void cleanup() {
        MDC.clear();
    }

    @Test
    void accountClientUsesInjectedBuilderAndPropagatesCorrelationAndTraceparent() throws Exception {
        AtomicReference<String> receivedCorr = new AtomicReference<>();
        AtomicReference<String> receivedTraceparent = new AtomicReference<>();
        String expectedTraceparent = "00-11112222333344445555666677778888-9999aaaabbbbcccc-01";

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/account/ACC1/debit", exchange -> {
            receivedCorr.set(exchange.getRequestHeaders().getFirst(TraceHeaders.CORRELATION_ID));
            receivedTraceparent.set(exchange.getRequestHeaders().getFirst(TraceHeaders.TRACEPARENT));
            byte[] ok = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, ok.length);
            exchange.getResponseBody().write(ok);
            exchange.close();
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            RestClient.Builder observedBuilder = RestClient.builder()
                    .requestInterceptor((req, body, exec) -> {
                        req.getHeaders().set(TraceHeaders.TRACEPARENT, expectedTraceparent);
                        return exec.execute(req, body);
                    });
            RestClientAccountServiceClient client = new RestClientAccountServiceClient(
                    "http://127.0.0.1:" + port,
                    "test-internal-secret-must-be-at-least-32-bytes",
                    observedBuilder);

            MDC.put(TraceHeaders.MDC_CORRELATION_ID, "corr-downstream-42");
            client.debit("ACC1", new BigDecimal("25.0000"), "REF-1", "tracing test");

            assertEquals("corr-downstream-42", receivedCorr.get());
            assertEquals(expectedTraceparent, receivedTraceparent.get());
        } finally {
            server.stop(0);
        }
    }
}
