package microbank.gateway_service;

import microbank.gateway_service.security.jwt.JwtAuthManager;
import microbank.gateway_service.security.jwt.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import static org.junit.jupiter.api.Assertions.*;

class GatewayServiceApplicationTests {

    private JwtUtil jwtUtil;
    private JwtAuthManager authManager;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil("gateway-test-secret-key-must-be-at-least-32-bytes!");
        authManager = new JwtAuthManager(jwtUtil);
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
}
