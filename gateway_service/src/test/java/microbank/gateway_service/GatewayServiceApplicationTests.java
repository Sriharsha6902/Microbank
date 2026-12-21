package microbank.gateway_service;

import microbank.common.security.InternalAuthSigner;
import microbank.common.tracing.TraceHeaders;
import microbank.gateway_service.filter.AuthHeaderPropagationFilter;
import microbank.gateway_service.security.jwt.JwtAuthManager;
import microbank.gateway_service.security.jwt.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class GatewayServiceApplicationTests {

    private JwtUtil jwtUtil;
    private JwtAuthManager authManager;
    private InternalAuthSigner signer;
    private AuthHeaderPropagationFilter filter;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil("gateway-test-secret-key-must-be-at-least-32-bytes!");
        authManager = new JwtAuthManager(jwtUtil);
        String internalSecret = "gateway-internal-test-secret-at-least-32-bytes!!";
        signer = new InternalAuthSigner(internalSecret);
        filter = new AuthHeaderPropagationFilter(internalSecret);
    }

    @Test
    void jwtAuthManagerAuthenticatesValidAccessToken() {
        String token = jwtUtil.generateToken("alice", "ROLE_USER");
        Authentication auth = authManager.authenticate(new UsernamePasswordAuthenticationToken(null, token)).block();
        assertNotNull(auth);
        assertEquals("alice", auth.getName());
        assertTrue(auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_USER")));
    }

    @Test
    void jwtAuthManagerRejectsRefreshToken() {
        String refresh = jwtUtil.generateRefreshToken("alice");
        assertThrows(BadCredentialsException.class,
                () -> authManager.authenticate(new UsernamePasswordAuthenticationToken(null, refresh)).block());
    }

    @Test
    void jwtAuthManagerRejectsMalformedToken() {
        assertThrows(BadCredentialsException.class,
                () -> authManager.authenticate(new UsernamePasswordAuthenticationToken(null, "not.a.jwt")).block());
    }

    @Test
    void filterStripsSpoofedHeadersOnUnauthenticatedRequest() {
        MockServerHttpRequest req = MockServerHttpRequest.get("/auth/login")
                .header(TraceHeaders.AUTHENTICATED_USER, "admin")
                .header(TraceHeaders.AUTHENTICATED_ROLES, "ROLE_ADMIN")
                .header(TraceHeaders.INTERNAL_AUTH, "fake")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(req);
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            captured.set(ex);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();
        assertNull(captured.get().getRequest().getHeaders().getFirst(TraceHeaders.AUTHENTICATED_USER));
        assertNull(captured.get().getRequest().getHeaders().getFirst(TraceHeaders.AUTHENTICATED_ROLES));
        assertNull(captured.get().getRequest().getHeaders().getFirst(TraceHeaders.INTERNAL_AUTH));
        assertNotNull(captured.get().getRequest().getHeaders().getFirst(TraceHeaders.CORRELATION_ID));
    }

    @Test
    void filterSignsVerifiedPrincipalAndOverwritesSpoofedHeaders() {
        MockServerHttpRequest req = MockServerHttpRequest.get("/account/ACC1")
                .header(TraceHeaders.AUTHENTICATED_USER, "spoofed")
                .build();
        Authentication principal = new UsernamePasswordAuthenticationToken(
                "alice", "tok", List.of(new SimpleGrantedAuthority("ROLE_USER")));
        ServerWebExchange exchange = MockServerWebExchange.from(req).mutate()
                .principal(Mono.just(principal)).build();
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            captured.set(ex);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();
        assertEquals("alice", captured.get().getRequest().getHeaders().getFirst(TraceHeaders.AUTHENTICATED_USER));
        String signed = captured.get().getRequest().getHeaders().getFirst(TraceHeaders.INTERNAL_AUTH);
        assertTrue(signer.verify(signed).isPresent());
        assertEquals("alice", signer.verify(signed).get().username());
    }

    @Test
    void filterEchoesCorrelationIdAndPreservesTraceparent() {
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        MockServerHttpRequest req = MockServerHttpRequest.get("/account/ACC1")
                .header(TraceHeaders.CORRELATION_ID, "corr-gw-777")
                .header(TraceHeaders.TRACEPARENT, traceparent)
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(req);
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            captured.set(ex);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();
        assertEquals("corr-gw-777", captured.get().getRequest().getHeaders().getFirst(TraceHeaders.CORRELATION_ID));
        assertEquals("corr-gw-777", exchange.getResponse().getHeaders().getFirst(TraceHeaders.CORRELATION_ID));
        assertEquals(traceparent, captured.get().getRequest().getHeaders().getFirst(TraceHeaders.TRACEPARENT));
    }
}
