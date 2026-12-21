package microbank.ledger_service.data;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import microbank.ledger_service.data.enums.EntryType;

import java.math.BigDecimal;
import java.time.Instant;

@Table(
        name = "ledger_entries",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_ledger_tx_acc_type",
                columnNames = {"transaction_id", "account_id", "entry_type"}
        )
)
@Entity
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class LedgerEntity {

    @Id
    @Column(name = "ledger_entry_id", length = 64)
    private String ledgerEntryId;

    @Column(name = "account_id", nullable = false, length = 64)
    private String accountId;

    @Column(name = "transaction_id", nullable = false, length = 64)
    private String transactionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 16)
    private EntryType entryType;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "description", nullable = false, length = 500)
    private String description;

    @Column(name = "entry_at", nullable = false)
    private Instant entryAt;
}
