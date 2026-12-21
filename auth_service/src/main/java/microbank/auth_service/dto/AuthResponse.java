package microbank.auth_service.dto;

public record AuthResponse(
        String accessToken,
        String refreshToken,
        String username,
        String roles,
        long expiresInSeconds
) {
}
