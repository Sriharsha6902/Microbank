package microbank.common.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

/**
 * Lightweight HMAC-SHA256 internal trust token signed by gateway-service or peer services.
 * Format: base64url(username|roles|issuer|epochSeconds).base64url(hmacSha256)
 */
public final class InternalAuthSigner {
    private static final String HMAC_ALG = "HmacSHA256";
    private static final long MAX_CLOCK_SKEW_SECONDS = 300;
    public static final String DEV_SECRET = "microbank-dev-internal-secret-must-be-at-least-32-bytes";

    public record Principal(String username, String roles, String issuer, long issuedAtEpochSeconds) {
        public boolean hasRole(String role) {
            if (roles == null || roles.isBlank()) return false;
            for (String r : roles.split(",")) {
                if (r.trim().equals(role)) return true;
            }
            return false;
        }

        public boolean isService() {
            return hasRole("ROLE_INTERNAL_SERVICE");
        }

        public boolean isAdmin() {
            return hasRole("ROLE_ADMIN");
        }
    }

    private final byte[] keyBytes;

    public InternalAuthSigner(String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("Internal auth secret must be at least 32 bytes");
        }
        this.keyBytes = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String sign(String username, String roles, String issuer) {
        String safeUser = sanitize(username);
        String safeRoles = sanitize(roles);
        String safeIssuer = sanitize(issuer);
        String payload = safeUser + "|" + safeRoles + "|" + safeIssuer + "|" + Instant.now().getEpochSecond();
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String encodedSig = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(hmac(encodedPayload.getBytes(StandardCharsets.UTF_8)));
        return encodedPayload + "." + encodedSig;
    }

    public Optional<Principal> verify(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        String[] parts = token.split("\\.");
        if (parts.length != 2) return Optional.empty();
        byte[] expected = hmac(parts[0].getBytes(StandardCharsets.UTF_8));
        byte[] actual;
        try {
            actual = Base64.getUrlDecoder().decode(parts[1]);
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
        if (!MessageDigest.isEqual(expected, actual)) return Optional.empty();
        String decoded;
        try {
            decoded = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
        String[] fields = decoded.split("\\|", 4);
        if (fields.length != 4) return Optional.empty();
        long ts;
        try {
            ts = Long.parseLong(fields[3]);
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - ts) > MAX_CLOCK_SKEW_SECONDS) return Optional.empty();
        return Optional.of(new Principal(fields[0], fields[1], fields[2], ts));
    }

    private byte[] hmac(byte[] data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(keyBytes, HMAC_ALG));
            return mac.doFinal(data);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute HMAC", ex);
        }
    }

    private String sanitize(String value) {
        return value == null ? "" : value.replace("|", "");
    }
}
