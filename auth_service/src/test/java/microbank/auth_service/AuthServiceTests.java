package microbank.auth_service;

import microbank.auth_service.dto.AuthResponse;
import microbank.auth_service.dto.LoginRequest;
import microbank.auth_service.dto.RefreshRequest;
import microbank.auth_service.dto.RegisterRequest;
import microbank.auth_service.entity.SessionEntity;
import microbank.auth_service.entity.UserEntity;
import microbank.auth_service.repository.SessionRepo;
import microbank.auth_service.repository.UserRepo;
import microbank.auth_service.security.JwtTokenService;
import microbank.auth_service.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTests {

    @Mock
    private UserRepo userRepo;
    @Mock
    private SessionRepo sessionRepo;

    private PasswordEncoder encoder;
    private JwtTokenService jwtService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        encoder = new BCryptPasswordEncoder();
        jwtService = new JwtTokenService("test-secret-key-must-be-at-least-32-bytes-long!!", 900, 86400);
        authService = new AuthService(userRepo, sessionRepo, encoder, jwtService);
    }

    @Test
    void registerLoginRefreshAndLogoutFlow() {
        when(userRepo.existsByUsername("alice")).thenReturn(false);
        when(userRepo.existsByEmail("alice@example.com")).thenReturn(false);
        when(userRepo.save(any(UserEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(sessionRepo.save(any(SessionEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthResponse registered = authService.register(new RegisterRequest("alice", "alice@example.com", "strongPass1!"));
        assertNotNull(registered.accessToken());
        assertNotNull(registered.refreshToken());
        assertEquals("alice", jwtService.parse(registered.accessToken()).getSubject());

        UserEntity stored = UserEntity.builder()
                .userId("USR-1").username("alice").email("alice@example.com")
                .passwordHash(encoder.encode("strongPass1!")).roles("ROLE_USER").enabled(true).build();
        when(userRepo.findByUsername("alice")).thenReturn(Optional.of(stored));
        AuthResponse loggedIn = authService.login(new LoginRequest("alice", "strongPass1!"));
        assertEquals("alice", loggedIn.username());

        SessionEntity activeSession = SessionEntity.builder()
                .sessionId("SES-1").username("alice").refreshToken(loggedIn.refreshToken())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600)).active(true).build();
        when(sessionRepo.findByRefreshTokenAndActiveTrue(loggedIn.refreshToken())).thenReturn(Optional.of(activeSession));

        AuthResponse rotated = authService.refresh(new RefreshRequest(loggedIn.refreshToken()));
        assertFalse(activeSession.isActive());
        assertNotNull(rotated.accessToken());

        when(sessionRepo.findByRefreshToken(rotated.refreshToken())).thenReturn(Optional.of(activeSession));
        authService.logout(new RefreshRequest(rotated.refreshToken()));
        assertFalse(activeSession.isActive());
    }

    @Test
    void accessTokenCannotBeUsedAsRefreshToken() {
        String access = jwtService.createAccessToken("alice", "ROLE_USER");
        assertThrows(BadCredentialsException.class, () -> authService.refresh(new RefreshRequest(access)));
    }

    @Test
    void badPasswordThrowsUnauthorized() {
        UserEntity stored = UserEntity.builder()
                .username("alice").passwordHash(encoder.encode("correct")).enabled(true).build();
        when(userRepo.findByUsername("alice")).thenReturn(Optional.of(stored));
        assertThrows(BadCredentialsException.class, () -> authService.login(new LoginRequest("alice", "wrong")));
    }

    @Test
    void logoutAllRevokesAllActiveSessions() {
        SessionEntity s1 = SessionEntity.builder().sessionId("S1").username("alice").active(true).build();
        SessionEntity s2 = SessionEntity.builder().sessionId("S2").username("alice").active(true).build();
        when(sessionRepo.findByUsernameAndActiveTrue("alice")).thenReturn(java.util.List.of(s1, s2));

        int revoked = authService.logoutAll("alice");
        assertEquals(2, revoked);
        assertFalse(s1.isActive());
        assertFalse(s2.isActive());
        verify(sessionRepo).saveAll(any());
    }
}
