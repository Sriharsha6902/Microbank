package microbank.loan_analytics_service.repository;

import microbank.loan_analytics_service.entity.LoanEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LoanRepo extends JpaRepository<LoanEntity, String> {
    List<LoanEntity> findByAccountIdOrderByCreatedAtDesc(String accountId);
}
