package microbank.auth_service.repository;

import microbank.auth_service.entity.SessionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SessionRepo extends JpaRepository<SessionEntity, String> {
    Optional<SessionEntity> findByRefreshTokenAndActiveTrue(String refreshToken);
    Optional<SessionEntity> findByRefreshToken(String refreshToken);
    List<SessionEntity> findByUsernameAndActiveTrue(String username);
}
