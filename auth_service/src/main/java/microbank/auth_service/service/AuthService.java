package microbank.auth_service.service;

import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import microbank.auth_service.dto.AuthResponse;
import microbank.auth_service.dto.LoginRequest;
import microbank.auth_service.dto.RefreshRequest;
import microbank.auth_service.dto.RegisterRequest;
import microbank.auth_service.entity.SessionEntity;
import microbank.auth_service.entity.UserEntity;
import microbank.auth_service.repository.SessionRepo;
import microbank.auth_service.repository.UserRepo;
import microbank.auth_service.security.JwtTokenService;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final UserRepo userRepo;
    private final SessionRepo sessionRepo;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        if (userRepo.existsByUsername(req.username())) {
            throw new IllegalArgumentException("Username already taken");
        }
        if (userRepo.existsByEmail(req.email())) {
            throw new IllegalArgumentException("Email already registered");
        }
        UserEntity user = UserEntity.builder()
                .userId("USR-" + UUID.randomUUID())
                .username(req.username())
                .email(req.email())
                .passwordHash(passwordEncoder.encode(req.password()))
                .roles("ROLE_USER")
                .enabled(true)
                .createdAt(Instant.now())
                .build();
        userRepo.save(user);
        return issueSession(user);
    }

    @Transactional
    public AuthResponse login(LoginRequest req) {
        UserEntity user = userRepo.findByUsername(req.username())
                .orElseThrow(() -> new BadCredentialsException("Invalid username or password"));
        if (!user.isEnabled() || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new BadCredentialsException("Invalid username or password");
        }
        return issueSession(user);
    }

    @Transactional
    public AuthResponse refresh(RefreshRequest req) {
        Claims claims;
        try {
            claims = jwtTokenService.parse(req.refreshToken());
        } catch (Exception ex) {
            throw new BadCredentialsException("Invalid refresh token");
        }
        if (!"refresh".equals(claims.get("type", String.class))) {
            throw new BadCredentialsException("Token is not a refresh token");
        }
        SessionEntity session = sessionRepo.findByRefreshTokenAndActiveTrue(req.refreshToken())
                .orElseThrow(() -> new BadCredentialsException("Refresh token revoked or unknown"));
        if (session.getExpiresAt().isBefore(Instant.now())) {
            session.setActive(false);
            sessionRepo.save(session);
            throw new BadCredentialsException("Refresh token expired");
        }
        UserEntity user = userRepo.findByUsername(session.getUsername())
                .orElseThrow(() -> new BadCredentialsException("User not found"));

        // Rotate refresh token
        session.setActive(false);
        sessionRepo.save(session);
        return issueSession(user);
    }

    @Transactional
    public void logout(RefreshRequest req) {
        sessionRepo.findByRefreshToken(req.refreshToken()).ifPresent(session -> {
            session.setActive(false);
            sessionRepo.save(session);
        });
    }

    @Transactional
    public int logoutAll(String username) {
        var active = sessionRepo.findByUsernameAndActiveTrue(username);
        active.forEach(s -> s.setActive(false));
        sessionRepo.saveAll(active);
        return active.size();
    }

    private AuthResponse issueSession(UserEntity user) {
        Instant now = Instant.now();
        String access = jwtTokenService.createAccessToken(user.getUsername(), user.getRoles());
        String refresh = jwtTokenService.createRefreshToken(user.getUsername());
        sessionRepo.save(SessionEntity.builder()
                .sessionId("SES-" + UUID.randomUUID())
                .username(user.getUsername())
                .refreshToken(refresh)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(jwtTokenService.getRefreshTtlSeconds()))
                .active(true)
                .build());
        return new AuthResponse(access, refresh, user.getUsername(), user.getRoles(), jwtTokenService.getAccessTtlSeconds());
    }
}
