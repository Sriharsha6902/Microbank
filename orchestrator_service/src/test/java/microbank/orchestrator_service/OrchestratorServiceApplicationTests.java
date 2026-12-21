package microbank.orchestrator_service;

import microbank.common.kafka.KafkaTopics;
import microbank.orchestrator_service.client.SagaParticipantClient;
import microbank.orchestrator_service.dto.SagaResponse;
import microbank.orchestrator_service.dto.SagaStatus;
import microbank.orchestrator_service.dto.TransferSagaRequest;
import microbank.orchestrator_service.service.TransferSagaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrchestratorServiceApplicationTests {

    @Mock
    private SagaParticipantClient participantClient;
    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    private TransferSagaService sagaService;

    @BeforeEach
    void setUp() {
        sagaService = new TransferSagaService(participantClient, kafkaTemplate);
    }

    @Test
    void transferSagaCompletesSuccessfully() {
        TransferSagaRequest req = new TransferSagaRequest("ACC1", "ACC2", new BigDecimal("50"), "pay", "k1");
        SagaResponse res = sagaService.executeTransfer(req);
        assertEquals(SagaStatus.COMPLETED, res.status());
        assertEquals(new BigDecimal("50.0000"), res.amount());
        assertTrue(res.steps().contains("CREDITED_TARGET"));
        verify(kafkaTemplate).send(eq(KafkaTopics.TRANSACTION_EVENTS), eq(res.sagaId()), any());
    }

    @Test
    void transferSagaCompensatesWhenCreditFails() {
        doThrow(new RuntimeException("target frozen")).when(participantClient)
                .creditAccount(eq("ACC2"), any(), any(), any());
        TransferSagaRequest req = new TransferSagaRequest("ACC1", "ACC2", new BigDecimal("75"), "pay", "k2");
        SagaResponse res = sagaService.executeTransfer(req);
        assertEquals(SagaStatus.COMPENSATED, res.status());
        assertTrue(res.steps().contains("COMPENSATED_SOURCE"));
        verify(participantClient).creditAccount(eq("ACC1"), eq(new BigDecimal("75.0000")), contains("-COMP"), any());
    }

    @Test
    void transferSagaFailsWithoutCompensationWhenDebitFails() {
        doThrow(new RuntimeException("insufficient funds")).when(participantClient)
                .debitAccount(eq("ACC1"), any(), any(), any());
        TransferSagaRequest req = new TransferSagaRequest("ACC1", "ACC2", new BigDecimal("999"), "pay", "k3");
        SagaResponse res = sagaService.executeTransfer(req);
        assertEquals(SagaStatus.FAILED, res.status());
        verify(participantClient, never()).creditAccount(any(), any(), any(), any());
    }

    @Test
    void sameAccountTransferRejected() {
        TransferSagaRequest req = new TransferSagaRequest("ACC1", "ACC1", BigDecimal.TEN, "bad", "k4");
        assertThrows(IllegalArgumentException.class, () -> sagaService.executeTransfer(req));
    }
}
