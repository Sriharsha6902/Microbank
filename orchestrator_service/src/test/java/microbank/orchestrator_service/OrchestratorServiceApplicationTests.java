package microbank.orchestrator_service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import microbank.orchestrator_service.client.SagaParticipantClient;
import microbank.orchestrator_service.dto.SagaResponse;
import microbank.orchestrator_service.dto.SagaStatus;
import microbank.orchestrator_service.dto.TransferSagaRequest;
import microbank.orchestrator_service.entity.OutboxEventEntity;
import microbank.orchestrator_service.entity.SagaInstanceEntity;
import microbank.orchestrator_service.repository.OutboxEventRepo;
import microbank.orchestrator_service.repository.SagaInstanceRepo;
import microbank.orchestrator_service.service.TransferSagaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrchestratorServiceApplicationTests {

    @Mock private SagaParticipantClient participantClient;
    @Mock private SagaInstanceRepo sagaRepo;
    @Mock private OutboxEventRepo outboxRepo;

    private TransferSagaService sagaService;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        sagaService = new TransferSagaService(participantClient, sagaRepo, outboxRepo, mapper);
    }

    @Test
    void transferSagaCompletesPersistsAndQueuesOutbox() {
        when(sagaRepo.findByIdempotencyKey("k1")).thenReturn(Optional.empty());
        when(sagaRepo.save(any(SagaInstanceEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(participantClient.fetchAccountEmail("ACC1")).thenReturn("alice@example.com");

        SagaResponse res = sagaService.executeTransfer(new TransferSagaRequest("ACC1", "ACC2", new BigDecimal("50"), "pay", "k1"));
        assertEquals(SagaStatus.COMPLETED, res.status());
        assertEquals(new BigDecimal("50.0000"), res.amount());
        assertTrue(res.steps().contains("CREDITED_TARGET"));
        verify(participantClient).debitAccount("ACC1", new BigDecimal("50.0000"), res.sagaId() + "-DEBIT", "pay");
        verify(participantClient).creditAccount("ACC2", new BigDecimal("50.0000"), res.sagaId() + "-CREDIT", "pay");
        verify(participantClient).recordTransaction("ACC1", "ACC2", new BigDecimal("50.0000"), "pay", "k1");
        verify(outboxRepo).save(any(OutboxEventEntity.class));
    }

    @Test
    void transferSagaReplaysExistingIdempotentResult() {
        SagaInstanceEntity prior = SagaInstanceEntity.builder()
                .sagaId("SAGA-1").idempotencyKey("dup").fromAccountId("ACC1").toAccountId("ACC2")
                .amount(new BigDecimal("50.0000")).status(SagaStatus.COMPLETED).stepsLog("DEBITED_SOURCE,CREDITED_TARGET").build();
        when(sagaRepo.findByIdempotencyKey("dup")).thenReturn(Optional.of(prior));

        SagaResponse res = sagaService.executeTransfer(new TransferSagaRequest("ACC1", "ACC2", new BigDecimal("50"), "pay", "dup"));
        assertEquals("SAGA-1", res.sagaId());
        assertEquals(SagaStatus.COMPLETED, res.status());
        verifyNoInteractions(participantClient, outboxRepo);
    }

    @Test
    void transferSagaCompensatesWhenCreditFails() {
        when(sagaRepo.findByIdempotencyKey("k2")).thenReturn(Optional.empty());
        when(sagaRepo.save(any(SagaInstanceEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new RuntimeException("target frozen")).when(participantClient)
                .creditAccount(eq("ACC2"), any(), any(), any());

        SagaResponse res = sagaService.executeTransfer(new TransferSagaRequest("ACC1", "ACC2", new BigDecimal("75"), "pay", "k2"));
        assertEquals(SagaStatus.COMPENSATED, res.status());
        assertTrue(res.steps().contains("COMPENSATED_SOURCE"));
        verify(participantClient).creditAccount(eq("ACC1"), eq(new BigDecimal("75.0000")), contains("-COMP"), any());
        verify(outboxRepo).save(any(OutboxEventEntity.class));
    }

    @Test
    void transferSagaFailsWithoutCompensationWhenDebitFails() {
        when(sagaRepo.findByIdempotencyKey("k3")).thenReturn(Optional.empty());
        when(sagaRepo.save(any(SagaInstanceEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new RuntimeException("insufficient funds")).when(participantClient)
                .debitAccount(eq("ACC1"), any(), any(), any());

        SagaResponse res = sagaService.executeTransfer(new TransferSagaRequest("ACC1", "ACC2", new BigDecimal("999"), "pay", "k3"));
        assertEquals(SagaStatus.FAILED, res.status());
        verify(participantClient, never()).creditAccount(any(), any(), any(), any());
    }

    @Test
    void sameAccountTransferRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> sagaService.executeTransfer(new TransferSagaRequest("ACC1", "ACC1", BigDecimal.TEN, "bad", "k4")));
    }
}
