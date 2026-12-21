package microbank.common.tracing;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.net.URI;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class CorrelationIdTracingTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void filterPreservesIncomingCorrelationIdAndClearsMdc() throws Exception {
        CorrelationIdFilter filter = new CorrelationIdFilter();
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/account/ACC1");
        req.addHeader(TraceHeaders.CORRELATION_ID, "corr-12345");
        MockHttpServletResponse res = new MockHttpServletResponse();
        AtomicReference<String> mdcInside = new AtomicReference<>();

        filter.doFilter(req, res, (r, s) -> mdcInside.set(MDC.get(TraceHeaders.MDC_CORRELATION_ID)));

        assertEquals("corr-12345", mdcInside.get());
        assertEquals("corr-12345", res.getHeader(TraceHeaders.CORRELATION_ID));
        assertNull(MDC.get(TraceHeaders.MDC_CORRELATION_ID));
    }

    @Test
    void filterGeneratesCorrelationIdWhenMissing() throws Exception {
        CorrelationIdFilter filter = new CorrelationIdFilter();
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/health");
        MockHttpServletResponse res = new MockHttpServletResponse();
        AtomicReference<String> mdcInside = new AtomicReference<>();

        filter.doFilter(req, res, (r, s) -> mdcInside.set(MDC.get(TraceHeaders.MDC_CORRELATION_ID)));

        assertNotNull(mdcInside.get());
        assertFalse(mdcInside.get().isBlank());
        assertEquals(mdcInside.get(), res.getHeader(TraceHeaders.CORRELATION_ID));
        assertNull(MDC.get(TraceHeaders.MDC_CORRELATION_ID));
    }

    @Test
    void clientInterceptorForwardsMdcCorrelationIdWithoutOverwritingExplicitHeader() throws Exception {
        CorrelationIdClientInterceptor interceptor = new CorrelationIdClientInterceptor();
        MDC.put(TraceHeaders.MDC_CORRELATION_ID, "mdc-corr-99");

        HttpRequest req1 = new MockClientHttpRequest(HttpMethod.POST, URI.create("http://account-service/account/A1/debit"));
        ClientHttpResponse resp = interceptor.intercept(req1, new byte[0],
                (request, body) -> new MockClientHttpResponse(new byte[0], HttpStatus.OK));
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        assertEquals("mdc-corr-99", req1.getHeaders().getFirst(TraceHeaders.CORRELATION_ID));

        HttpRequest req2 = new MockClientHttpRequest(HttpMethod.GET, URI.create("http://account-service/account/A1"));
        req2.getHeaders().set(TraceHeaders.CORRELATION_ID, "explicit-corr");
        interceptor.intercept(req2, new byte[0],
                (request, body) -> new MockClientHttpResponse(new byte[0], HttpStatus.OK));
        assertEquals("explicit-corr", req2.getHeaders().getFirst(TraceHeaders.CORRELATION_ID));
    }
}
