package microbank.common.tracing;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Servlet filter that ensures every incoming request has an X-Correlation-Id,
 * binds it to SLF4J MDC under {@link TraceHeaders#MDC_CORRELATION_ID}, and echoes
 * it on the HTTP response header for end-to-end correlation alongside W3C traceparent.
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String existing = request.getHeader(TraceHeaders.CORRELATION_ID);
        String correlationId = (existing == null || existing.isBlank())
                ? UUID.randomUUID().toString()
                : existing.trim();

        MDC.put(TraceHeaders.MDC_CORRELATION_ID, correlationId);
        response.setHeader(TraceHeaders.CORRELATION_ID, correlationId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(TraceHeaders.MDC_CORRELATION_ID);
        }
    }
}
