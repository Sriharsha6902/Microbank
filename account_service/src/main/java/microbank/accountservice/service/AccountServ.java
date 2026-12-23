package microbank.accountservice.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import microbank.accountservice.dtos.AccountCreateRequest;
import microbank.accountservice.dtos.AccountResponse;
import microbank.accountservice.dtos.AccountUpdateRequest;
import microbank.accountservice.dtos.BalanceUpdateRequest;
import microbank.accountservice.dtos.TransferRequest;
import microbank.accountservice.dtos.TransferResponse;
import microbank.accountservice.entity.AccountEntity;
import microbank.accountservice.entity.AccountStatus;
import microbank.accountservice.entity.BalanceOperationEntity;
import microbank.accountservice.entity.OutboxEventEntity;
import microbank.accountservice.exceptions.AccountAlreadyExistsException;
import microbank.accountservice.exceptions.AccountNotFoundException;
import microbank.accountservice.exceptions.AccountUpdateException;
import microbank.accountservice.exceptions.InsufficientBalanceException;
import microbank.accountservice.repository.AccountRepo;
import microbank.accountservice.repository.BalanceOperationRepo;
import microbank.accountservice.repository.OutboxEventRepo;
import microbank.accountservice.util.AccountUtils;
import microbank.common.enums.CommonEnums;
import microbank.common.events.AccountEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@RequiredArgsConstructor
@Service
public class AccountServ {
    private final AccountRepo accountRepo;
    private final BalanceOperationRepo operationRepo;
    private final OutboxEventRepo outboxRepo;
    private final AccountUtils accountUtils;
    private final ObjectMapper objectMapper;

    @Transactional
    public AccountResponse createAccount(AccountCreateRequest req) {
        if (accountRepo.findByEmail(req.email()).isPresent()) {
            throw new AccountAlreadyExistsException("Account already exists with this email address");
        }
        if (accountRepo.findByUsername(req.username()).isPresent()) {
            throw new AccountAlreadyExistsException("Account already exists with this username");
        }

        BigDecimal opening = req.initialBalance() == null
                ? MoneyUtils.ZERO
                : MoneyUtils.requireNonNegative(req.initialBalance());

        AccountEntity entity = AccountEntity.builder()
                .accountId(accountUtils.createAccountId())
                .username(req.username())
                .firstName(req.firstName())
                .lastName(req.lastName())
                .contactNo(req.contactNo())
                .alternateContactNo(req.alternateContactNo())
                .email(req.email())
                .balance(opening)
                .status(AccountStatus.ACTIVE)
                .build();

        try {
            AccountEntity saved = accountRepo.save(entity);
            enqueueOutbox(CommonEnums.ACCOUNT_CREATED.getValue(), saved);
            return toResponse(saved, "Account Created");
        } catch (DataIntegrityViolationException ex) {
            throw new AccountAlreadyExistsException("Account already exists with the supplied email or username");
        }
    }

    @Transactional
    public AccountResponse updateAccount(String accountId, AccountUpdateRequest req) {
        AccountEntity existing = findEntity(accountId);
        requireActive(existing);
        if (req.firstName() != null) existing.setFirstName(req.firstName());
        if (req.lastName() != null) existing.setLastName(req.lastName());
        if (req.contactNo() != null) existing.setContactNo(req.contactNo());
        if (req.alternateContactNo() != null) existing.setAlternateContactNo(req.alternateContactNo());
        if (req.email() != null) existing.setEmail(req.email());

        try {
            AccountEntity saved = accountRepo.save(existing);
            enqueueOutbox(CommonEnums.ACCOUNT_UPDATED.getValue(), saved);
            return toResponse(saved, "Account Updated");
        } catch (DataIntegrityViolationException ex) {
            throw new AccountUpdateException("Cannot update account with the given details");
        }
    }

    @Transactional
    public AccountResponse deleteAccount(String accountId) {
        AccountEntity existing = findEntity(accountId);
        if (existing.getStatus() == AccountStatus.CLOSED) {
            return toResponse(existing, "Account Already Closed");
        }
        if (existing.getBalance().compareTo(BigDecimal.ZERO) != 0) {
            throw new AccountUpdateException("Cannot close account with non-zero balance: " + existing.getBalance());
        }
        existing.setStatus(AccountStatus.CLOSED);
        AccountEntity saved = accountRepo.save(existing);
        enqueueOutbox(CommonEnums.ACCOUNT_DELETED.getValue(), saved);
        return toResponse(saved, "Account Closed");
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(String accountId) {
        return toResponse(findEntity(accountId), "Account Retrieved");
    }

    @Transactional
    public AccountResponse debitAccount(String accountId, BalanceUpdateRequest req) {
        AccountEntity existing = findEntityForUpdate(accountId);
        if (isIdempotentReplay(req.referenceId(), accountId, "DEBIT")) {
            return toResponse(existing, "Account Debit Already Processed");
        }
        requireActive(existing);
        BigDecimal delta = MoneyUtils.requirePositive(req.amount());
        BigDecimal current = MoneyUtils.requireNonNegative(existing.getBalance());
        if (current.compareTo(delta) < 0) {
            throw new InsufficientBalanceException("Insufficient balance for account " + accountId);
        }
        existing.setBalance(MoneyUtils.normalize(current.subtract(delta)));
        recordOperation(req.referenceId(), accountId, "DEBIT", delta);
        AccountEntity saved = accountRepo.save(existing);
        enqueueOutbox(CommonEnums.ACCOUNT_DEBITED.getValue(), saved);
        return toResponse(saved, "Account Debited");
    }

    @Transactional
    public AccountResponse creditAccount(String accountId, BalanceUpdateRequest req) {
        AccountEntity existing = findEntityForUpdate(accountId);
        if (isIdempotentReplay(req.referenceId(), accountId, "CREDIT")) {
            return toResponse(existing, "Account Credit Already Processed");
        }
        requireActive(existing);
        BigDecimal delta = MoneyUtils.requirePositive(req.amount());
        BigDecimal current = MoneyUtils.requireNonNegative(existing.getBalance());
        existing.setBalance(MoneyUtils.normalize(current.add(delta)));
        recordOperation(req.referenceId(), accountId, "CREDIT", delta);
        AccountEntity saved = accountRepo.save(existing);
        enqueueOutbox(CommonEnums.ACCOUNT_CREDITED.getValue(), saved);
        return toResponse(saved, "Account Credited");
    }

    /**
     * Atomically debits the source account and credits the destination account in a single
     * PostgreSQL transaction using deterministic lock ordering (SELECT ... FOR UPDATE) to
     * prevent deadlocks, lost updates, and partial transfers under high concurrency.
     */
    @Transactional
    public TransferResponse transfer(TransferRequest req) {
        if (req.fromAccountId().equals(req.toAccountId())) {
            throw new IllegalArgumentException("fromAccountId and toAccountId must differ");
        }
        BigDecimal amount = MoneyUtils.requirePositive(req.amount());
        String firstId = req.fromAccountId().compareTo(req.toAccountId()) < 0
                ? req.fromAccountId() : req.toAccountId();
        String secondId = firstId.equals(req.fromAccountId()) ? req.toAccountId() : req.fromAccountId();

        AccountEntity first = findEntityForUpdate(firstId);
        AccountEntity second = findEntityForUpdate(secondId);
        AccountEntity from = req.fromAccountId().equals(firstId) ? first : second;
        AccountEntity to = req.toAccountId().equals(firstId) ? first : second;

        String debitRef = req.referenceId() + "-DEBIT";
        String creditRef = req.referenceId() + "-CREDIT";
        boolean debitDone = isIdempotentReplay(debitRef, from.getAccountId(), "DEBIT");
        boolean creditDone = isIdempotentReplay(creditRef, to.getAccountId(), "CREDIT");
        if (debitDone && creditDone) {
            return new TransferResponse(from.getAccountId(), to.getAccountId(), amount,
                    from.getBalance(), to.getBalance(), from.getEmail(),
                    "Transfer Already Processed", true, true);
        }
        if (debitDone || creditDone) {
            throw new AccountUpdateException("Inconsistent partial idempotency state for reference " + req.referenceId());
        }

        requireActive(from);
        requireActive(to);
        BigDecimal fromBal = MoneyUtils.requireNonNegative(from.getBalance());
        BigDecimal toBal = MoneyUtils.requireNonNegative(to.getBalance());
        if (fromBal.compareTo(amount) < 0) {
            throw new InsufficientBalanceException("Insufficient balance for account " + from.getAccountId());
        }

        from.setBalance(MoneyUtils.normalize(fromBal.subtract(amount)));
        to.setBalance(MoneyUtils.normalize(toBal.add(amount)));
        recordOperation(debitRef, from.getAccountId(), "DEBIT", amount);
        recordOperation(creditRef, to.getAccountId(), "CREDIT", amount);
        AccountEntity savedFrom = accountRepo.save(from);
        AccountEntity savedTo = accountRepo.save(to);
        enqueueOutbox(CommonEnums.ACCOUNT_DEBITED.getValue(), savedFrom);
        enqueueOutbox(CommonEnums.ACCOUNT_CREDITED.getValue(), savedTo);
        return new TransferResponse(savedFrom.getAccountId(), savedTo.getAccountId(), amount,
                savedFrom.getBalance(), savedTo.getBalance(), savedFrom.getEmail(),
                "Transfer Completed", false, true);
    }

    private boolean isIdempotentReplay(String referenceId, String accountId, String operationType) {
        if (referenceId == null || referenceId.isBlank()) {
            return false;
        }
        BalanceOperationEntity prior = operationRepo.findById(referenceId).orElse(null);
        if (prior == null) {
            return false;
        }
        if (!prior.getAccountId().equals(accountId) || !prior.getOperationType().equals(operationType)) {
            throw new AccountUpdateException(
                    "Reference ID " + referenceId + " already used for "
                            + prior.getOperationType() + " on account " + prior.getAccountId());
        }
        return true;
    }

    @Transactional(readOnly = true)
    public boolean isOwnedBy(String accountId, String username) {
        return accountRepo.findById(accountId)
                .map(a -> a.getUsername().equals(username))
                .orElse(true); // let handler return 404 for unknown account
    }

    private void recordOperation(String refId, String accountId, String type, BigDecimal amount) {
        if (refId == null || refId.isBlank()) return;
        operationRepo.save(BalanceOperationEntity.builder()
                .referenceId(refId)
                .accountId(accountId)
                .operationType(type)
                .amount(amount)
                .createdAt(Instant.now())
                .build());
    }

    private void requireActive(AccountEntity account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountUpdateException("Account is not active: " + account.getStatus());
        }
    }

    private AccountEntity findEntity(String accountId) {
        return accountRepo.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountId));
    }

    private AccountEntity findEntityForUpdate(String accountId) {
        return accountRepo.findByIdForUpdate(accountId)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountId));
    }

    private void enqueueOutbox(String eventType, AccountEntity account) {
        String eventId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        AccountEvent event = new AccountEvent(
                eventId,
                eventType,
                account.getAccountId(),
                account.getUsername(),
                account.getEmail(),
                account.getFirstName() + " " + account.getLastName(),
                now
        );
        try {
            outboxRepo.save(OutboxEventEntity.builder()
                    .eventId(eventId)
                    .topic(KafkaTopics.ACCOUNT_EVENTS)
                    .eventKey(account.getAccountId())
                    .eventType(eventType)
                    .payloadJson(objectMapper.writeValueAsString(event))
                    .published(false)
                    .createdAt(now)
                    .build());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox event", ex);
        }
    }

    private AccountResponse toResponse(AccountEntity a, String message) {
        return AccountResponse.builder()
                .accountId(a.getAccountId())
                .username(a.getUsername())
                .firstName(a.getFirstName())
                .lastName(a.getLastName())
                .contactNo(a.getContactNo())
                .alternateContactNo(a.getAlternateContactNo())
                .email(a.getEmail())
                .balance(a.getBalance())
                .message(message)
                .success(true)
                .build();
    }
}
