package microbank.gateway_service.security.repository;

import microbank.gateway_service.security.entity.SessionEntity;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

public interface SecurityRepo extends ReactiveCrudRepository<SessionEntity, String> {
    Mono<Boolean> existsByRefreshTokenAndActiveTrue(String refreshToken);
    Mono<SessionEntity> findByRefreshTokenAndActiveTrue(String refreshToken);
    Mono<SessionEntity> findByUsernameAndActiveTrue(String username);
}
