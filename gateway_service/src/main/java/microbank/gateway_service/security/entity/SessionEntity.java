package microbank.gateway_service.security.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;

@Table("auth_sessions")
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Data
public class SessionEntity {
    @Id
    @Column("session_id")
    private String sessionId;

    @Column("refresh_token")
    private String refreshToken;

    @Column("username")
    private String username;

    @Column("issued_at")
    private Instant issuedAt;

    @Column("expires_at")
    private Instant expiresAt;

    @Column("active")
    private boolean active;
}
