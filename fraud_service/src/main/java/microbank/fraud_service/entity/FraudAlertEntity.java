package microbank.fraud_service.entity;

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
@Table(name = "fraud_alerts")
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class FraudAlertEntity {
    @Id
    @Column(name = "transaction_id", length = 64)
    private String transactionId;

    @Column(name = "event_id", nullable = false, length = 64)
    private String eventId;

    @Column(name = "from_account_id", length = 64)
    private String fromAccountId;

    @Column(name = "to_account_id", length = 64)
    private String toAccountId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "risk_score", nullable = false)
    private int riskScore;

    @Column(name = "ml_probability", nullable = false, precision = 7, scale = 6)
    private BigDecimal mlProbability;

    @Column(name = "model_source", nullable = false, length = 32)
    private String modelSource;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "features_json", nullable = false, columnDefinition = "TEXT")
    private String featuresJson;

    @Column(name = "flagged", nullable = false)
    private boolean flagged;

    @Column(name = "confirmed_fraud")
    private Boolean confirmedFraud;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;
}
