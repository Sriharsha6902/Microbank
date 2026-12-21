package microbank.accountservice.repository;

import microbank.accountservice.entity.BalanceOperationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BalanceOperationRepo extends JpaRepository<BalanceOperationEntity, String> {
}
