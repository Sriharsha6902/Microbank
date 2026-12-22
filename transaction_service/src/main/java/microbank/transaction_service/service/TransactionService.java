package microbank.transaction_service.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import microbank.transaction_service.client.AccountServiceClient;
import microbank.transaction_service.dto.TransactionResDto;
import microbank.transaction_service.entity.OutboxEventEntity;
import microbank.transaction_service.entity.TransactionEntity;
import microbank.transaction_service.enums.TransactionStatus;
import microbank.transaction_service.enums.TransactionType;
import microbank.transaction_service.exceptions.TransactionCreationException;
import microbank.transaction_service.exceptions.TransactionProcessingException;
import microbank.transaction_service.repository.OutboxEventRepo;
import microbank.transaction_service.repository.TransactionRepo;
import microbank.transaction_service.util.TransactionUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RequiredArgsConstructor
@Service
public class TransactionService {
    private final TransactionRepo transactionRepo;
    private final OutboxEventRepo outboxRepo;
    private final TransactionUtils transactionUtils;
    private final AccountServiceClient accountClient;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    public TransactionResDto createTransaction(TransactionEntity tx) {
        Optional<TransactionEntity> existing = findExistingByIdempotencyKey(tx.getIdempotencyKey());
        if (existing.isPresent()) {
            return transactionUtils.mapFromEntity(existing.get());
        }
        try {
            tx.setAmount(MoneyUtils.requirePositive(tx.getAmount()));
            if (tx.getStatus() == null) {
                tx.setStatus(TransactionStatus.PENDING);
            }
            return transactionUtils.mapFromEntity(saveShortTx(tx));
        } catch (Exception e) {
            throw new TransactionCreationException(e.getMessage());
        }
    }

    /**
     * Intentionally NOT @Transactional so database connections are NOT held open across HTTP calls.
     */
    public TransactionResDto transferAmount(TransactionEntity tx) {
        Optional<TransactionEntity> existing = findExistingByIdempotencyKey(tx.getIdempotencyKey());
        if (existing.isPresent()) {
            return transactionUtils.mapFromEntity(existing.get());
        }
        validateAccount(tx.getFromAccountId(), "fromAccountId is required for transfer");
        validateAccount(tx.getToAccountId(), "toAccountId is required for transfer");
        if (tx.getFromAccountId().equals(tx.getToAccountId())) {
            throw new TransactionCreationException("fromAccountId and toAccountId must differ");
        }

        tx.setTransactionType(TransactionType.TRANSFER);
        BigDecimal amount = MoneyUtils.requirePositive(tx.getAmount());
        tx.setAmount(amount);
        tx.setStatus(TransactionStatus.PENDING);
        saveShortTx(tx);

        boolean debited = false;
        try {
            accountClient.debit(tx.getFromAccountId(), amount, tx.getTransactionId() + "-DEBIT", tx.getDescription());
            debited = true;
            accountClient.credit(tx.getToAccountId(), amount, tx.getTransactionId() + "-CREDIT", tx.getDescription());
            String email = accountClient.fetchAccountEmail(tx.getFromAccountId());
            return completeAndEnqueue(tx, TransactionStatus.SUCCESS, null, email);
        } catch (Exception ex) {
            String email = accountClient.fetchAccountEmail(tx.getFromAccountId());
            if (debited) {
                try {
                    accountClient.credit(tx.getFromAccountId(), amount, tx.getTransactionId() + "-REV", "Compensation refund");
                    completeAndEnqueue(tx, TransactionStatus.REVERSED, ex.getMessage(), email);
                } catch (Exception compEx) {
                    completeAndEnqueue(tx, TransactionStatus.FAILED, "Credit & compensation failed: " + compEx.getMessage(), email);
                }
            } else {
                completeAndEnqueue(tx, TransactionStatus.FAILED, ex.getMessage(), email);
            }
            throw new TransactionProcessingException("Transfer failed: " + ex.getMessage());
        }
    }

    public TransactionResDto withdrawAmount(TransactionEntity tx) {
        Optional<TransactionEntity> existing = findExistingByIdempotencyKey(tx.getIdempotencyKey());
        if (existing.isPresent()) {
            return transactionUtils.mapFromEntity(existing.get());
        }
        validateAccount(tx.getFromAccountId(), "fromAccountId is required for withdrawal");
        tx.setTransactionType(TransactionType.WITHDRAWAL);
        BigDecimal amount = MoneyUtils.requirePositive(tx.getAmount());
        tx.setAmount(amount);
        tx.setStatus(TransactionStatus.PENDING);
        saveShortTx(tx);

        try {
            accountClient.debit(tx.getFromAccountId(), amount, tx.getTransactionId(), tx.getDescription());
            String email = accountClient.fetchAccountEmail(tx.getFromAccountId());
            return completeAndEnqueue(tx, TransactionStatus.SUCCESS, null, email);
        } catch (Exception ex) {
            String email = accountClient.fetchAccountEmail(tx.getFromAccountId());
            completeAndEnqueue(tx, TransactionStatus.FAILED, ex.getMessage(), email);
            throw new TransactionProcessingException("Withdrawal failed: " + ex.getMessage());
        }
    }

    public TransactionResDto depositAmount(TransactionEntity tx) {
        Optional<TransactionEntity> existing = findExistingByIdempotencyKey(tx.getIdempotencyKey());
        if (existing.isPresent()) {
            return transactionUtils.mapFromEntity(existing.get());
        }
        validateAccount(tx.getToAccountId(), "toAccountId is required for deposit");
        tx.setTransactionType(TransactionType.DEPOSIT);
        BigDecimal amount = MoneyUtils.requirePositive(tx.getAmount());
        tx.setAmount(amount);
        tx.setStatus(TransactionStatus.PENDING);
        saveShortTx(tx);

        try {
            accountClient.credit(tx.getToAccountId(), amount, tx.getTransactionId(), tx.getDescription());
            String email = accountClient.fetchAccountEmail(tx.getToAccountId());
            return completeAndEnqueue(tx, TransactionStatus.SUCCESS, null, email);
        } catch (Exception ex) {
            String email = accountClient.fetchAccountEmail(tx.getToAccountId());
            completeAndEnqueue(tx, TransactionStatus.FAILED, ex.getMessage(), email);
            throw new TransactionProcessingException("Deposit failed: " + ex.getMessage());
        }
    }

    public TransactionResDto getTransaction(String transactionId) {
        TransactionEntity entity = transactionRepo.findById(transactionId)
                .orElseThrow(() -> new TransactionCreationException("Transaction not found: " + transactionId));
        return transactionUtils.mapFromEntity(entity);
    }

    public List<TransactionResDto> getByAccount(String accountId) {
        return transactionRepo.findByFromAccountIdOrToAccountId(accountId, accountId).stream()
                .map(transactionUtils::mapFromEntity)
                .toList();
    }

    public Page<TransactionResDto> getByAccountPaged(String accountId, Pageable pageable) {
        return transactionRepo.findByFromAccountIdOrToAccountId(accountId, accountId, pageable)
                .map(transactionUtils::mapFromEntity);
    }

    private Optional<TransactionEntity> findExistingByIdempotencyKey(String key) {
        if (key == null || key.isBlank()) return Optional.empty();
        return transactionRepo.findByIdempotencyKey(key);
    }

    private void validateAccount(String accountId, String message) {
        if (accountId == null || accountId.isBlank()) {
            throw new TransactionCreationException(message);
        }
    }

    private TransactionEntity saveShortTx(TransactionEntity tx) {
        if (txTemplate != null) {
            return txTemplate.execute(status -> transactionRepo.save(tx));
        }
        return transactionRepo.save(tx);
    }

    private TransactionResDto completeAndEnqueue(TransactionEntity tx, TransactionStatus status,
                                                 String failureReason, String email) {
        Instant now = Instant.now();
        tx.setStatus(status);
        tx.setProcessedAt(now);
        tx.setFailureReason(failureReason);

        Runnable work = () -> {
            TransactionEntity saved = transactionRepo.save(tx);
            String eventId = UUID.randomUUID().toString();
            TransactionCompletedEvent event = new TransactionCompletedEvent(
                    eventId,
                    saved.getTransactionId(),
                    saved.getTransactionCode(),
                    saved.getTransactionType().name(),
                    saved.getStatus().name(),
                    saved.getFromAccountId(),
                    saved.getToAccountId(),
                    saved.getAmount(),
                    saved.getDescription(),
                    email,
                    now
            );
            try {
                outboxRepo.save(OutboxEventEntity.builder()
                        .eventId(eventId)
                        .topic(KafkaTopics.TRANSACTION_EVENTS)
                        .eventKey(saved.getTransactionId())
                        .eventType("TRANSACTION_" + saved.getStatus().name())
                        .payloadJson(objectMapper.writeValueAsString(event))
                        .published(false)
                        .createdAt(now)
                        .build());
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException("Failed to serialize tx outbox event", ex);
            }
        };

        if (txTemplate != null) {
            txTemplate.executeWithoutResult(s -> work.run());
        } else {
            work.run();
        }
        return transactionUtils.mapFromEntity(tx);
    }
}
