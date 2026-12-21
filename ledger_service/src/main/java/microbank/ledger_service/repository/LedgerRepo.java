package microbank.ledger_service.repository;

import microbank.ledger_service.data.LedgerEntity;
import microbank.ledger_service.data.enums.EntryType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LedgerRepo extends JpaRepository<LedgerEntity, String> {
    List<LedgerEntity> findByAccountIdOrderByEntryAtDesc(String accountId);
    Page<LedgerEntity> findByAccountIdOrderByEntryAtDesc(String accountId, Pageable pageable);
    List<LedgerEntity> findByTransactionIdOrderByEntryAtAsc(String transactionId);
    boolean existsByTransactionIdAndAccountIdAndEntryType(String transactionId, String accountId, EntryType entryType);
}
