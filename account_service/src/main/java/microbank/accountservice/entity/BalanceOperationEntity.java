package microbank.accountservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "balance_operations")
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class BalanceOperationEntity {
    @Id
    @Column(name = "reference_id", length = 128)
    private String referenceId;

    @Column(name = "account_id", nullable = false, length = 64)
    private String accountId;

    @Column(name = "operation_type", nullable = false, length = 16)
    private String operationType;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
