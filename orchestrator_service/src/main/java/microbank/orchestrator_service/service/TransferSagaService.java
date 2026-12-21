package microbank.orchestrator_service.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import microbank.orchestrator_service.client.SagaParticipantClient;
import microbank.orchestrator_service.dto.SagaResponse;
import microbank.orchestrator_service.dto.SagaStatus;
import microbank.orchestrator_service.dto.TransferSagaRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransferSagaService {
    private final SagaParticipantClient participantClient;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public SagaResponse executeTransfer(TransferSagaRequest req) {
        if (req.fromAccountId().equals(req.toAccountId())) {
            throw new IllegalArgumentException("fromAccountId and toAccountId must be different");
        }
        String sagaId = "SAGA-" + UUID.randomUUID();
        BigDecimal amount = MoneyUtils.requirePositive(req.amount());
        List<String> steps = new ArrayList<>();
        boolean debited = false;

        try {
            participantClient.verifyAccount(req.fromAccountId());
            steps.add("VERIFIED_SOURCE");
            participantClient.verifyAccount(req.toAccountId());
            steps.add("VERIFIED_TARGET");

            participantClient.debitAccount(req.fromAccountId(), amount, sagaId, req.description());
            debited = true;
            steps.add("DEBITED_SOURCE");

            participantClient.creditAccount(req.toAccountId(), amount, sagaId, req.description());
            steps.add("CREDITED_TARGET");

            publishOutcome(sagaId, req, amount, "SUCCESS");
            steps.add("EVENT_PUBLISHED");
            return new SagaResponse(sagaId, SagaStatus.COMPLETED, req.fromAccountId(), req.toAccountId(), amount, steps, null);
        } catch (Exception ex) {
            log.warn("Saga {} failed after steps {}: {}", sagaId, steps, ex.getMessage());
            if (debited) {
                try {
                    participantClient.creditAccount(req.fromAccountId(), amount, sagaId + "-COMP", "Saga compensation refund");
                    steps.add("COMPENSATED_SOURCE");
                    publishOutcome(sagaId, req, amount, "REVERSED");
                    return new SagaResponse(sagaId, SagaStatus.COMPENSATED, req.fromAccountId(), req.toAccountId(), amount, steps, ex.getMessage());
                } catch (Exception compEx) {
                    steps.add("COMPENSATION_FAILED");
                    publishOutcome(sagaId, req, amount, "FAILED");
                    return new SagaResponse(sagaId, SagaStatus.FAILED, req.fromAccountId(), req.toAccountId(), amount, steps,
                            "Primary error: " + ex.getMessage() + "; Compensation error: " + compEx.getMessage());
                }
            }
            publishOutcome(sagaId, req, amount, "FAILED");
            return new SagaResponse(sagaId, SagaStatus.FAILED, req.fromAccountId(), req.toAccountId(), amount, steps, ex.getMessage());
        }
    }

    private void publishOutcome(String sagaId, TransferSagaRequest req, BigDecimal amount, String status) {
        TransactionCompletedEvent event = new TransactionCompletedEvent(
                UUID.randomUUID().toString(),
                sagaId,
                req.idempotencyKey(),
                "TRANSFER",
                status,
                req.fromAccountId(),
                req.toAccountId(),
                amount,
                req.description(),
                null,
                Instant.now()
        );
        kafkaTemplate.send(KafkaTopics.TRANSACTION_EVENTS, sagaId, event);
    }
}
