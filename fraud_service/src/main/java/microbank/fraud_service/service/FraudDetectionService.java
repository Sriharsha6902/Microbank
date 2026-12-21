package microbank.fraud_service.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import microbank.common.events.FraudAlertEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import microbank.fraud_service.entity.FraudAlertEntity;
import microbank.fraud_service.entity.FraudTxEventEntity;
import microbank.fraud_service.ml.ExternalMlClient;
import microbank.fraud_service.ml.FraudFeatures;
import microbank.fraud_service.ml.MlFraudModel;
import microbank.fraud_service.repository.FraudAlertRepo;
import microbank.fraud_service.repository.FraudTxEventRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class FraudDetectionService {
    private static final BigDecimal ROUND_THOUSAND = new BigDecimal("1000");

    private final FraudAlertRepo alertRepo;
    private final FraudTxEventRepo txEventRepo;
    private final MlFraudModel mlModel;
    private final ExternalMlClient externalMlClient;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final int flagScoreThreshold;

    public FraudDetectionService(
            FraudAlertRepo alertRepo,
            FraudTxEventRepo txEventRepo,
            MlFraudModel mlModel,
            ExternalMlClient externalMlClient,
            KafkaTemplate<String, Object> kafkaTemplate,
            ObjectMapper objectMapper,
            @Value("${microbank.fraud.flag-score-threshold:60}") int flagScoreThreshold) {
        this.alertRepo = alertRepo;
        this.txEventRepo = txEventRepo;
        this.mlModel = mlModel;
        this.externalMlClient = externalMlClient;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.flagScoreThreshold = flagScoreThreshold;
    }

    @Transactional
    public FraudAlertEvent evaluate(TransactionCompletedEvent tx) {
        BigDecimal amount = MoneyUtils.requirePositive(tx.amount());
        Instant now = tx.occurredAt() == null ? Instant.now() : tx.occurredAt();

        FraudFeatures features = extractFeatures(tx.fromAccountId(), tx.toAccountId(), amount, now);
        if (tx.fromAccountId() != null && !tx.fromAccountId().isBlank()) {
            txEventRepo.save(FraudTxEventEntity.builder()
                    .id(UUID.randomUUID().toString())
                    .fromAccountId(tx.fromAccountId())
                    .toAccountId(tx.toAccountId())
                    .amount(amount)
                    .occurredAt(now)
                    .build());
        }

        MlFraudModel.Prediction localPred = mlModel.predict(features);
        Optional<Double> externalProb = externalMlClient.score(features);
        double finalProb = externalProb.orElse(localPred.probability());
        String modelSource = externalProb.isPresent() ? "EXTERNAL_ML" : "EMBEDDED_LOGISTIC_ML";
        int riskScore = (int) Math.round(Math.max(0.0, Math.min(1.0, finalProb)) * 100.0);
        boolean flagged = riskScore >= flagScoreThreshold;
        String reason = localPred.topReason() + " (p=" + BigDecimal.valueOf(finalProb).setScale(4, RoundingMode.HALF_EVEN) + ")";
        String eventId = UUID.randomUUID().toString();

        alertRepo.save(FraudAlertEntity.builder()
                .transactionId(tx.transactionId())
                .eventId(eventId)
                .fromAccountId(tx.fromAccountId())
                .toAccountId(tx.toAccountId())
                .amount(amount)
                .riskScore(riskScore)
                .mlProbability(BigDecimal.valueOf(finalProb).setScale(6, RoundingMode.HALF_EVEN))
                .modelSource(modelSource)
                .reason(reason)
                .featuresJson(serialize(features.asMap()))
                .flagged(flagged)
                .occurredAt(now)
                .build());

        FraudAlertEvent alert = new FraudAlertEvent(
                eventId, tx.transactionId(), tx.fromAccountId(), tx.toAccountId(),
                amount, riskScore, reason, flagged, now
        );
        // Only emit flagged alerts to keep fraud-events topic high-signal
        if (flagged) {
            kafkaTemplate.send(KafkaTopics.FRAUD_EVENTS, tx.transactionId(), alert);
        }
        return alert;
    }

    @Transactional
    public Map<String, Object> submitFeedback(String transactionId, boolean confirmedFraud) {
        FraudAlertEntity alert = alertRepo.findById(transactionId)
                .orElseThrow(() -> new IllegalArgumentException("Alert not found: " + transactionId));
        alert.setConfirmedFraud(confirmedFraud);
        alertRepo.save(alert);

        FraudFeatures features = deserializeFeatures(alert.getFeaturesJson());
        mlModel.update(features, confirmedFraud);
        return mlModel.snapshot();
    }

    @Transactional(readOnly = true)
    public List<FraudAlertEvent> getFlaggedAlerts() {
        return alertRepo.findByFlaggedTrueOrderByOccurredAtDesc().stream().map(this::toEvent).toList();
    }

    @Transactional(readOnly = true)
    public Page<FraudAlertEvent> getFlaggedAlertsPaged(Pageable pageable) {
        return alertRepo.findByFlaggedTrueOrderByOccurredAtDesc(pageable).map(this::toEvent);
    }

    @Transactional(readOnly = true)
    public FraudAlertEvent getAlertByTransaction(String transactionId) {
        return alertRepo.findById(transactionId).map(this::toEvent).orElse(null);
    }

    public Map<String, Object> getModelSnapshot() {
        return mlModel.snapshot();
    }

    @Scheduled(fixedDelayString = "${microbank.fraud.cleanup-ms:3600000}")
    @Transactional
    public void pruneExpiredWindowEvents() {
        txEventRepo.deleteByOccurredAtBefore(Instant.now().minusSeconds(86400));
    }

    private FraudFeatures extractFeatures(String fromAccountId, String toAccountId, BigDecimal amount, Instant now) {
        double logAmount = Math.log1p(amount.doubleValue()) / 2.0;
        double isRoundLarge = (amount.compareTo(new BigDecimal("5000")) >= 0
                && amount.remainder(ROUND_THOUSAND).compareTo(BigDecimal.ZERO) == 0) ? 1.0 : 0.0;
        int utcHour = now.atZone(ZoneOffset.UTC).getHour();
        double isOffHours = (utcHour >= 0 && utcHour < 5) ? 1.0 : 0.0;

        double velMin = 0.0;
        double velHour = 0.0;
        double ratioToMean = 1.0;
        double isNewCounterparty = 0.0;

        if (fromAccountId != null && !fromAccountId.isBlank()) {
            List<FraudTxEventEntity> lastHour = txEventRepo.findByFromAccountIdAndOccurredAtAfter(
                    fromAccountId, now.minusSeconds(3600));
            Instant oneMinAgo = now.minusSeconds(60);
            velHour = lastHour.size();
            velMin = lastHour.stream().filter(e -> e.getOccurredAt().isAfter(oneMinAgo)).count();
            if (!lastHour.isEmpty()) {
                double avg = lastHour.stream().mapToDouble(e -> e.getAmount().doubleValue()).average().orElse(1.0);
                ratioToMean = avg > 0 ? Math.min(amount.doubleValue() / avg, 5.0) : 1.0;
            }
            if (toAccountId != null && !toAccountId.isBlank()) {
                isNewCounterparty = txEventRepo.countByFromAccountIdAndToAccountId(fromAccountId, toAccountId) == 0 ? 1.0 : 0.0;
            }
        }
        return new FraudFeatures(logAmount, ratioToMean, velMin, velHour, isRoundLarge, isOffHours, isNewCounterparty);
    }

    private FraudAlertEvent toEvent(FraudAlertEntity a) {
        return new FraudAlertEvent(a.getEventId(), a.getTransactionId(), a.getFromAccountId(),
                a.getToAccountId(), a.getAmount(), a.getRiskScore(), a.getReason(), a.isFlagged(), a.getOccurredAt());
    }

    private String serialize(Map<String, Double> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException ex) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private FraudFeatures deserializeFeatures(String json) {
        try {
            Map<String, Number> m = objectMapper.readValue(json, Map.class);
            return new FraudFeatures(
                    num(m, "logAmount"), num(m, "amountToMeanRatio"), num(m, "velocityPerMinute"),
                    num(m, "velocityPerHour"), num(m, "isRoundLargeAmount"),
                    num(m, "isOffHoursUtc"), num(m, "isNewCounterparty")
            );
        } catch (Exception ex) {
            return new FraudFeatures(0, 0, 0, 0, 0, 0, 0);
        }
    }

    private double num(Map<String, Number> m, String key) {
        Number v = m.get(key);
        return v == null ? 0.0 : v.doubleValue();
    }
}
