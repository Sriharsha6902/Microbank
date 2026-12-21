package microbank.fraud_service;

import microbank.common.events.FraudAlertEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.fraud_service.service.FraudDetectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class FraudServiceTests {

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    private FraudDetectionService service;

    @BeforeEach
    void setUp() {
        service = new FraudDetectionService(kafkaTemplate, new BigDecimal("10000"), 60, 3);
    }

    @Test
    void lowValueTransactionIsNotFlagged() {
        FraudAlertEvent alert = service.evaluate(new TransactionCompletedEvent(
                "e1", "TX1", "R1", "TRANSFER", "SUCCESS", "ACC1", "ACC2",
                new BigDecimal("50"), "lunch", null, Instant.now()));
        assertFalse(alert.flagged());
        assertEquals(0, alert.riskScore());
        verify(kafkaTemplate).send(eq(KafkaTopics.FRAUD_EVENTS), eq("TX1"), eq(alert));
    }

    @Test
    void highValueRoundTransactionIsFlagged() {
        FraudAlertEvent alert = service.evaluate(new TransactionCompletedEvent(
                "e2", "TX2", "R2", "TRANSFER", "SUCCESS", "ACC1", "ACC2",
                new BigDecimal("15000"), "wire", null, Instant.now()));
        assertTrue(alert.flagged());
        assertTrue(alert.reason().contains("HIGH_VALUE"));
        assertTrue(alert.reason().contains("LARGE_ROUND_AMOUNT"));
        assertEquals(1, service.getFlaggedAlerts().size());
    }

    @Test
    void velocitySpikeIncreasesRiskScore() {
        Instant now = Instant.now();
        service.evaluate(new TransactionCompletedEvent("e1", "TX-V1", "R1", "TRANSFER", "SUCCESS", "ACC9", "ACC2", BigDecimal.TEN, null, null, now));
        service.evaluate(new TransactionCompletedEvent("e2", "TX-V2", "R2", "TRANSFER", "SUCCESS", "ACC9", "ACC2", BigDecimal.TEN, null, null, now.plusSeconds(5)));
        FraudAlertEvent third = service.evaluate(new TransactionCompletedEvent("e3", "TX-V3", "R3", "TRANSFER", "SUCCESS", "ACC9", "ACC2", BigDecimal.TEN, null, null, now.plusSeconds(10)));
        assertTrue(third.reason().contains("VELOCITY_SPIKE"));
        assertEquals(40, third.riskScore());
    }
}
