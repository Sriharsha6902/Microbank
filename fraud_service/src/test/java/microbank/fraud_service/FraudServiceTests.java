package microbank.fraud_service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import microbank.common.events.FraudAlertEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.fraud_service.entity.FraudAlertEntity;
import microbank.fraud_service.entity.FraudTxEventEntity;
import microbank.fraud_service.kafka.FraudKafkaListener;
import microbank.fraud_service.ml.ExternalMlClient;
import microbank.fraud_service.ml.FraudFeatures;
import microbank.fraud_service.ml.MlFraudModel;
import microbank.fraud_service.repository.FraudAlertRepo;
import microbank.fraud_service.repository.FraudTxEventRepo;
import microbank.fraud_service.service.FraudDetectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FraudServiceTests {

    @Mock private FraudAlertRepo alertRepo;
    @Mock private FraudTxEventRepo txEventRepo;
    @Mock private ExternalMlClient externalMlClient;
    @Mock private KafkaTemplate<String, Object> kafkaTemplate;

    private MlFraudModel mlModel;
    private FraudDetectionService service;

    @BeforeEach
    void setUp() {
        mlModel = new MlFraudModel(0.1);
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        service = new FraudDetectionService(alertRepo, txEventRepo, mlModel, externalMlClient, kafkaTemplate, mapper, 60);
    }

    @Test
    void lowRiskTransactionIsPersistedButNotPublishedToKafka() {
        when(txEventRepo.findByFromAccountIdAndOccurredAtAfter(any(), any())).thenReturn(List.of());
        when(txEventRepo.countByFromAccountIdAndToAccountId("ACC1", "ACC2")).thenReturn(5L);
        when(externalMlClient.score(any())).thenReturn(Optional.empty());

        FraudAlertEvent alert = service.evaluate(new TransactionCompletedEvent(
                "e1", "TX1", "R1", "TRANSFER", "SUCCESS", "ACC1", "ACC2",
                new BigDecimal("25"), "lunch", null, Instant.parse("2026-12-21T14:00:00Z")));

        assertFalse(alert.flagged());
        verify(alertRepo).save(any(FraudAlertEntity.class));
        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    void highAnomalyOffHoursBurstTransactionIsFlaggedAndPublished() {
        Instant now = Instant.parse("2026-12-21T02:30:00Z"); // off-hours UTC
        when(txEventRepo.findByFromAccountIdAndOccurredAtAfter(eq("ACC1"), any())).thenReturn(List.of(
                FraudTxEventEntity.builder().amount(new BigDecimal("100")).occurredAt(now.minusSeconds(20)).build(),
                FraudTxEventEntity.builder().amount(new BigDecimal("100")).occurredAt(now.minusSeconds(15)).build(),
                FraudTxEventEntity.builder().amount(new BigDecimal("100")).occurredAt(now.minusSeconds(10)).build()
        ));
        when(txEventRepo.countByFromAccountIdAndToAccountId("ACC1", "NEW-ACC")).thenReturn(0L);
        when(externalMlClient.score(any())).thenReturn(Optional.empty());

        FraudAlertEvent alert = service.evaluate(new TransactionCompletedEvent(
                "e2", "TX2", "R2", "TRANSFER", "SUCCESS", "ACC1", "NEW-ACC",
                new BigDecimal("15000"), "wire", null, now));

        assertTrue(alert.flagged());
        assertTrue(alert.riskScore() >= 60);
        verify(kafkaTemplate).send(eq(KafkaTopics.FRAUD_EVENTS), eq("TX2"), eq(alert));
    }

    @Test
    void onlineSgdFeedbackAdjustsModelProbabilityUpward() {
        FraudFeatures risky = new FraudFeatures(4.5, 4.0, 2.0, 3.0, 1.0, 1.0, 1.0);
        double before = mlModel.predict(risky).probability();
        for (int i = 0; i < 5; i++) {
            mlModel.update(risky, true);
        }
        double after = mlModel.predict(risky).probability();
        assertTrue(after >= before);
        assertEquals(5L, mlModel.snapshot().get("feedbackUpdates"));
    }

    @Test
    void failedTransactionsAreSkippedByKafkaListener() {
        FraudKafkaListener listener = new FraudKafkaListener(service);
        listener.onTransaction(new TransactionCompletedEvent(
                "e3", "TX3", "R3", "TRANSFER", "FAILED", "ACC1", "ACC2",
                new BigDecimal("50000"), "failed", null, Instant.now()));
        verifyNoInteractions(alertRepo, txEventRepo, kafkaTemplate);
    }
}
