package microbank.transaction_service.service;

import lombok.RequiredArgsConstructor;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import microbank.transaction_service.client.AccountServiceClient;
import microbank.transaction_service.dto.TransactionResDto;
import microbank.transaction_service.entity.TransactionEntity;
import microbank.transaction_service.enums.TransactionStatus;
import microbank.transaction_service.enums.TransactionType;
import microbank.transaction_service.exceptions.TransactionCreationException;
import microbank.transaction_service.exceptions.TransactionProcessingException;
import microbank.transaction_service.repository.TransactionRepo;
import microbank.transaction_service.util.TransactionUtils;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RequiredArgsConstructor
@Service
public class TransactionService {
    private final TransactionRepo transactionRepo;
    private final TransactionUtils transactionUtils;
    private final AccountServiceClient accountClient;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    @Transactional
    public TransactionResDto createTransaction(TransactionEntity tx) {
        Optional<TransactionEntity> existing = findExistingByIdempotencyKey(tx.getIdempotencyKey());
        if (existing.isPresent()) {
            return transactionUtils.mapFromEntity(existing.get());
        }
        try {
            tx.setAmount(MoneyUtils.requirePositive(tx.getAmount()));
            tx.setStatus(TransactionStatus.PENDING);
            return transactionUtils.mapFromEntity(transactionRepo.save(tx));
        } catch (Exception e) {
            throw new TransactionCreationException(e.getMessage());
        }
    }

    @Transactional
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
        transactionRepo.save(tx);

        boolean debited = false;
        try {
            accountClient.debit(tx.getFromAccountId(), amount, tx.getTransactionId(), tx.getDescription());
            debited = true;
            accountClient.credit(tx.getToAccountId(), amount, tx.getTransactionId(), tx.getDescription());
            return completeAndPublish(tx, TransactionStatus.SUCCESS, null);
        } catch (Exception ex) {
            if (debited) {
                try {
                    accountClient.credit(tx.getFromAccountId(), amount, tx.getTransactionId() + "-REV", "Compensation refund");
                    completeAndPublish(tx, TransactionStatus.REVERSED, ex.getMessage());
                } catch (Exception compEx) {
                    completeAndPublish(tx, TransactionStatus.FAILED, "Credit & compensation failed: " + compEx.getMessage());
                }
            } else {
                completeAndPublish(tx, TransactionStatus.FAILED, ex.getMessage());
            }
            throw new TransactionProcessingException("Transfer failed: " + ex.getMessage());
        }
    }

    @Transactional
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
        transactionRepo.save(tx);

        try {
            accountClient.debit(tx.getFromAccountId(), amount, tx.getTransactionId(), tx.getDescription());
            return completeAndPublish(tx, TransactionStatus.SUCCESS, null);
        } catch (Exception ex) {
            completeAndPublish(tx, TransactionStatus.FAILED, ex.getMessage());
            throw new TransactionProcessingException("Withdrawal failed: " + ex.getMessage());
        }
    }

    @Transactional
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
        transactionRepo.save(tx);

        try {
            accountClient.credit(tx.getToAccountId(), amount, tx.getTransactionId(), tx.getDescription());
            return completeAndPublish(tx, TransactionStatus.SUCCESS, null);
        } catch (Exception ex) {
            completeAndPublish(tx, TransactionStatus.FAILED, ex.getMessage());
            throw new TransactionProcessingException("Deposit failed: " + ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public TransactionResDto getTransaction(String transactionId) {
        TransactionEntity entity = transactionRepo.findById(transactionId)
                .orElseThrow(() -> new TransactionCreationException("Transaction not found: " + transactionId));
        return transactionUtils.mapFromEntity(entity);
    }

    @Transactional(readOnly = true)
    public List<TransactionResDto> getByAccount(String accountId) {
        return transactionRepo.findByFromAccountIdOrToAccountId(accountId, accountId).stream()
                .map(transactionUtils::mapFromEntity)
                .toList();
    }

    private Optional<TransactionEntity> findExistingByIdempotencyKey(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        return transactionRepo.findByIdempotencyKey(key);
    }

    private void validateAccount(String accountId, String message) {
        if (accountId == null || accountId.isBlank()) {
            throw new TransactionCreationException(message);
        }
    }

    private TransactionResDto completeAndPublish(TransactionEntity tx, TransactionStatus status, String failureReason) {
        Instant now = Instant.now();
        tx.setStatus(status);
        tx.setProcessedAt(now);
        tx.setFailureReason(failureReason);
        TransactionEntity saved = transactionRepo.save(tx);

        TransactionCompletedEvent event = new TransactionCompletedEvent(
                UUID.randomUUID().toString(),
                saved.getTransactionId(),
                saved.getTransactionCode(),
                saved.getTransactionType().name(),
                saved.getStatus().name(),
                saved.getFromAccountId(),
                saved.getToAccountId(),
                saved.getAmount(),
                saved.getDescription(),
                null,
                now
        );

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    kafkaTemplate.send(KafkaTopics.TRANSACTION_EVENTS, saved.getTransactionId(), event);
                }
            });
        } else {
            kafkaTemplate.send(KafkaTopics.TRANSACTION_EVENTS, saved.getTransactionId(), event);
        }
        return transactionUtils.mapFromEntity(saved);
    }
}
