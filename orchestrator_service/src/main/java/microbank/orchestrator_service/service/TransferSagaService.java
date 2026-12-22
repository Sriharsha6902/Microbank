package microbank.orchestrator_service.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import microbank.orchestrator_service.client.SagaParticipantClient;
import microbank.orchestrator_service.dto.SagaResponse;
import microbank.orchestrator_service.dto.SagaStatus;
import microbank.orchestrator_service.dto.TransferSagaRequest;
import microbank.orchestrator_service.entity.OutboxEventEntity;
import microbank.orchestrator_service.entity.SagaInstanceEntity;
import microbank.orchestrator_service.repository.OutboxEventRepo;
import microbank.orchestrator_service.repository.SagaInstanceRepo;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransferSagaService {
    private final SagaParticipantClient participantClient;
    private final SagaInstanceRepo sagaRepo;
    private final OutboxEventRepo outboxRepo;
    private final ObjectMapper objectMapper;

    public SagaResponse executeTransfer(TransferSagaRequest req) {
        if (req.fromAccountId().equals(req.toAccountId())) {
            throw new IllegalArgumentException("fromAccountId and toAccountId must be different");
        }
        Optional<SagaInstanceEntity> existing = sagaRepo.findByIdempotencyKey(req.idempotencyKey());
        if (existing.isPresent()) {
            return toResponse(existing.get());
        }

        String sagaId = "SAGA-" + UUID.randomUUID();
        BigDecimal amount = MoneyUtils.requirePositive(req.amount());
        List<String> steps = new ArrayList<>();
        Instant now = Instant.now();
        SagaInstanceEntity saga = SagaInstanceEntity.builder()
                .sagaId(sagaId)
                .idempotencyKey(req.idempotencyKey())
                .fromAccountId(req.fromAccountId())
                .toAccountId(req.toAccountId())
                .amount(amount)
                .status(SagaStatus.IN_PROGRESS)
                .stepsLog("")
                .createdAt(now)
                .updatedAt(now)
                .build();
        sagaRepo.save(saga);

        boolean debited = false;
        try {
            participantClient.verifyAccount(req.fromAccountId());
            steps.add("VERIFIED_SOURCE");
            participantClient.verifyAccount(req.toAccountId());
            steps.add("VERIFIED_TARGET");

            participantClient.debitAccount(req.fromAccountId(), amount, sagaId + "-DEBIT", req.description());
            debited = true;
            steps.add("DEBITED_SOURCE");
            persistSteps(saga, SagaStatus.IN_PROGRESS, steps, null);

            participantClient.creditAccount(req.toAccountId(), amount, sagaId + "-CREDIT", req.description());
            steps.add("CREDITED_TARGET");

            String email = participantClient.fetchAccountEmail(req.fromAccountId());
            participantClient.recordTransaction(req.fromAccountId(), req.toAccountId(), amount, req.description(), req.idempotencyKey());
            enqueueOutcome(sagaId, req, amount, "SUCCESS", email);
            steps.add("EVENT_QUEUED");
            persistSteps(saga, SagaStatus.COMPLETED, steps, null);
            return new SagaResponse(sagaId, SagaStatus.COMPLETED, req.fromAccountId(), req.toAccountId(), amount, steps, null);
        } catch (Exception ex) {
            log.warn("Saga {} failed after steps {}: {}", sagaId, steps, ex.getMessage());
            String email = participantClient.fetchAccountEmail(req.fromAccountId());
            if (debited) {
                try {
                    participantClient.creditAccount(req.fromAccountId(), amount, sagaId + "-COMP", "Saga compensation refund");
                    steps.add("COMPENSATED_SOURCE");
                    enqueueOutcome(sagaId, req, amount, "REVERSED", email);
                    persistSteps(saga, SagaStatus.COMPENSATED, steps, ex.getMessage());
                    return new SagaResponse(sagaId, SagaStatus.COMPENSATED, req.fromAccountId(), req.toAccountId(), amount, steps, ex.getMessage());
                } catch (Exception compEx) {
                    steps.add("COMPENSATION_FAILED");
                    String msg = "Primary error: " + ex.getMessage() + "; Compensation error: " + compEx.getMessage();
                    enqueueOutcome(sagaId, req, amount, "FAILED", email);
                    persistSteps(saga, SagaStatus.FAILED, steps, msg);
                    return new SagaResponse(sagaId, SagaStatus.FAILED, req.fromAccountId(), req.toAccountId(), amount, steps, msg);
                }
            }
            enqueueOutcome(sagaId, req, amount, "FAILED", email);
            persistSteps(saga, SagaStatus.FAILED, steps, ex.getMessage());
            return new SagaResponse(sagaId, SagaStatus.FAILED, req.fromAccountId(), req.toAccountId(), amount, steps, ex.getMessage());
        }
    }

    public SagaResponse getSaga(String sagaId) {
        return sagaRepo.findById(sagaId)
                .map(this::toResponse)
                .orElseThrow(() -> new IllegalArgumentException("Saga not found: " + sagaId));
    }

    private void persistSteps(SagaInstanceEntity saga, SagaStatus status, List<String> steps, String error) {
        saga.setStatus(status);
        saga.setStepsLog(String.join(",", steps));
        saga.setErrorMessage(error == null ? null : error.substring(0, Math.min(error.length(), 490)));
        saga.setUpdatedAt(Instant.now());
        sagaRepo.save(saga);
    }

    private void enqueueOutcome(String sagaId, TransferSagaRequest req, BigDecimal amount, String status, String email) {
        String eventId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        TransactionCompletedEvent event = new TransactionCompletedEvent(
                eventId,
                sagaId,
                req.idempotencyKey(),
                "TRANSFER",
                status,
                req.fromAccountId(),
                req.toAccountId(),
                amount,
                req.description(),
                email,
                now
        );
        try {
            outboxRepo.save(OutboxEventEntity.builder()
                    .eventId(eventId)
                    .topic(KafkaTopics.TRANSACTION_EVENTS)
                    .eventKey(sagaId)
                    .eventType("TRANSACTION_" + status)
                    .payloadJson(objectMapper.writeValueAsString(event))
                    .published(false)
                    .createdAt(now)
                    .build());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize saga outbox event", ex);
        }
    }

    private SagaResponse toResponse(SagaInstanceEntity s) {
        List<String> steps = (s.getStepsLog() == null || s.getStepsLog().isBlank())
                ? List.of()
                : Arrays.asList(s.getStepsLog().split(","));
        return new SagaResponse(s.getSagaId(), s.getStatus(), s.getFromAccountId(), s.getToAccountId(),
                s.getAmount(), steps, s.getErrorMessage());
    }
}
