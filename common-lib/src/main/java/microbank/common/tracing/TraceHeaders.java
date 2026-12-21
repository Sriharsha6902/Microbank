package microbank.common.tracing;

public final class TraceHeaders {
    public static final String CORRELATION_ID = "X-Correlation-Id";
    public static final String TRACEPARENT = "traceparent";
    public static final String AUTHENTICATED_USER = "X-Authenticated-User";
    public static final String AUTHENTICATED_ROLES = "X-Authenticated-Roles";
    public static final String MDC_CORRELATION_ID = "correlationId";

    private TraceHeaders() {
    }
}
