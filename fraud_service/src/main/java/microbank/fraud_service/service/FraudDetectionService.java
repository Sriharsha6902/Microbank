package microbank.fraud_service.service;

import microbank.common.events.FraudAlertEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class FraudDetectionService {
    private static final BigDecimal ROUND_THOUSAND = new BigDecimal("1000");

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final BigDecimal highValueThreshold;
    private final int flagScoreThreshold;
    private final int velocityLimit;

    private final Map<String, Deque<Instant>> recentByAccount = new ConcurrentHashMap<>();
    private final Map<String, FraudAlertEvent> alertsByTx = new ConcurrentHashMap<>();

    public FraudDetectionService(
            KafkaTemplate<String, Object> kafkaTemplate,
            @Value("${microbank.fraud.high-value-threshold:10000.0000}") BigDecimal highValueThreshold,
            @Value("${microbank.fraud.flag-score-threshold:60}") int flagScoreThreshold,
            @Value("${microbank.fraud.velocity-limit-per-minute:3}") int velocityLimit) {
        this.kafkaTemplate = kafkaTemplate;
        this.highValueThreshold = MoneyUtils.normalize(highValueThreshold);
        this.flagScoreThreshold = flagScoreThreshold;
        this.velocityLimit = velocityLimit;
    }

    public FraudAlertEvent evaluate(TransactionCompletedEvent tx) {
        BigDecimal amount = MoneyUtils.requirePositive(tx.amount());
        Instant now = tx.occurredAt() == null ? Instant.now() : tx.occurredAt();
        int score = 0;
        List<String> reasons = new ArrayList<>();

        if (amount.compareTo(highValueThreshold) >= 0) {
            score += 60;
            reasons.add("HIGH_VALUE");
        }
        if (amount.compareTo(new BigDecimal("5000")) >= 0 && amount.remainder(ROUND_THOUSAND).compareTo(BigDecimal.ZERO) == 0) {
            score += 20;
            reasons.add("LARGE_ROUND_AMOUNT");
        }
        if (tx.fromAccountId() != null && isVelocitySpike(tx.fromAccountId(), now)) {
            score += 40;
            reasons.add("VELOCITY_SPIKE");
        }

        boolean flagged = score >= flagScoreThreshold;
        String reason = reasons.isEmpty() ? "LOW_RISK" : String.join(",", reasons);
        FraudAlertEvent alert = new FraudAlertEvent(
                UUID.randomUUID().toString(),
                tx.transactionId(),
                tx.fromAccountId(),
                tx.toAccountId(),
                amount,
                Math.min(score, 100),
                reason,
                flagged,
                now
        );
        alertsByTx.put(tx.transactionId(), alert);
        kafkaTemplate.send(KafkaTopics.FRAUD_EVENTS, tx.transactionId(), alert);
        return alert;
    }

    public List<FraudAlertEvent> getFlaggedAlerts() {
        return alertsByTx.values().stream().filter(FraudAlertEvent::flagged).toList();
    }

    public FraudAlertEvent getAlertByTransaction(String transactionId) {
        return alertsByTx.get(transactionId);
    }

    private boolean isVelocitySpike(String accountId, Instant now) {
        Deque<Instant> window = recentByAccount.computeIfAbsent(accountId, k -> new ArrayDeque<>());
        Instant cutoff = now.minusSeconds(60);
        synchronized (window) {
            while (!window.isEmpty() && window.peekFirst().isBefore(cutoff)) {
                window.pollFirst();
            }
            window.addLast(now);
            return window.size() >= velocityLimit;
        }
    }
}
