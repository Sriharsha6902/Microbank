package microbank.accountservice.service;

import lombok.RequiredArgsConstructor;
import microbank.accountservice.dtos.AccountCreateRequest;
import microbank.accountservice.dtos.AccountResponse;
import microbank.accountservice.dtos.AccountUpdateRequest;
import microbank.accountservice.dtos.BalanceUpdateRequest;
import microbank.accountservice.entity.AccountEntity;
import microbank.accountservice.exceptions.AccountAlreadyExistsException;
import microbank.accountservice.exceptions.AccountNotFoundException;
import microbank.accountservice.exceptions.AccountUpdateException;
import microbank.accountservice.exceptions.InsufficientBalanceException;
import microbank.accountservice.repository.AccountRepo;
import microbank.accountservice.util.AccountUtils;
import microbank.common.enums.CommonEnums;
import microbank.common.events.AccountEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@RequiredArgsConstructor
@Service
public class AccountServ {
    private final AccountRepo accountRepo;
    private final AccountUtils accountUtils;
    private final KafkaTemplate<String, Object> kafkaTemplate;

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
                .build();

        try {
            AccountEntity saved = accountRepo.save(entity);
            publishAfterCommit(CommonEnums.ACCOUNT_CREATED.getValue(), saved);
            return toResponse(saved, "Account Created");
        } catch (DataIntegrityViolationException ex) {
            throw new AccountAlreadyExistsException("Account already exists with the supplied email or username");
        }
    }

    @Transactional
    public AccountResponse updateAccount(String accountId, AccountUpdateRequest req) {
        AccountEntity existing = findEntity(accountId);
        if (req.firstName() != null) existing.setFirstName(req.firstName());
        if (req.lastName() != null) existing.setLastName(req.lastName());
        if (req.contactNo() != null) existing.setContactNo(req.contactNo());
        if (req.alternateContactNo() != null) existing.setAlternateContactNo(req.alternateContactNo());
        if (req.email() != null) existing.setEmail(req.email());

        try {
            AccountEntity saved = accountRepo.save(existing);
            publishAfterCommit(CommonEnums.ACCOUNT_UPDATED.getValue(), saved);
            return toResponse(saved, "Account Updated");
        } catch (DataIntegrityViolationException ex) {
            throw new AccountUpdateException("Cannot update account with the given details");
        }
    }

    @Transactional
    public AccountResponse deleteAccount(String accountId) {
        AccountEntity existing = findEntity(accountId);
        accountRepo.delete(existing);
        publishAfterCommit(CommonEnums.ACCOUNT_DELETED.getValue(), existing);
        return toResponse(existing, "Account Deleted");
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(String accountId) {
        return toResponse(findEntity(accountId), "Account Retrieved");
    }

    @Transactional
    public AccountResponse debitAccount(String accountId, BalanceUpdateRequest req) {
        AccountEntity existing = findEntity(accountId);
        BigDecimal delta = MoneyUtils.requirePositive(req.amount());
        BigDecimal current = MoneyUtils.requireNonNegative(existing.getBalance());
        if (current.compareTo(delta) < 0) {
            throw new InsufficientBalanceException("Insufficient balance for account " + accountId);
        }
        existing.setBalance(MoneyUtils.normalize(current.subtract(delta)));
        AccountEntity saved = accountRepo.save(existing);
        publishAfterCommit(CommonEnums.ACCOUNT_DEBITED.getValue(), saved);
        return toResponse(saved, "Account Debited");
    }

    @Transactional
    public AccountResponse creditAccount(String accountId, BalanceUpdateRequest req) {
        AccountEntity existing = findEntity(accountId);
        BigDecimal delta = MoneyUtils.requirePositive(req.amount());
        BigDecimal current = MoneyUtils.requireNonNegative(existing.getBalance());
        existing.setBalance(MoneyUtils.normalize(current.add(delta)));
        AccountEntity saved = accountRepo.save(existing);
        publishAfterCommit(CommonEnums.ACCOUNT_CREDITED.getValue(), saved);
        return toResponse(saved, "Account Credited");
    }

    private AccountEntity findEntity(String accountId) {
        return accountRepo.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountId));
    }

    private void publishAfterCommit(String eventType, AccountEntity account) {
        AccountEvent event = new AccountEvent(
                UUID.randomUUID().toString(),
                eventType,
                account.getAccountId(),
                account.getUsername(),
                account.getEmail(),
                account.getFirstName() + " " + account.getLastName(),
                Instant.now()
        );
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    kafkaTemplate.send(KafkaTopics.ACCOUNT_EVENTS, account.getAccountId(), event);
                }
            });
        } else {
            kafkaTemplate.send(KafkaTopics.ACCOUNT_EVENTS, account.getAccountId(), event);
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
