package microbank.transaction_service.repository;

import microbank.transaction_service.entity.TransactionEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TransactionRepo extends JpaRepository<TransactionEntity, String> {
    Optional<TransactionEntity> findByIdempotencyKey(String idempotencyKey);
    List<TransactionEntity> findByFromAccountIdOrToAccountId(String fromAccountId, String toAccountId);
    Page<TransactionEntity> findByFromAccountIdOrToAccountId(String fromAccountId, String toAccountId, Pageable pageable);
}
