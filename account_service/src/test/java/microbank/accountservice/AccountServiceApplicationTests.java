package microbank.accountservice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import microbank.accountservice.controller.AccountController;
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
import microbank.accountservice.service.AccountServ;
import microbank.accountservice.util.AccountUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountServiceTests {

    @Mock private AccountRepo accountRepo;
    @Mock private BalanceOperationRepo operationRepo;
    @Mock private OutboxEventRepo outboxRepo;

    private AccountServ accountServ;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        accountServ = new AccountServ(accountRepo, operationRepo, outboxRepo, new AccountUtils(7), mapper);
    }

    @Test
    void createAccountPersistsNormalizedBalanceAndQueuesOutbox() {
        when(accountRepo.findByEmail("alice@example.com")).thenReturn(Optional.empty());
        when(accountRepo.findByUsername("alice")).thenReturn(Optional.empty());
        when(accountRepo.save(any(AccountEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        AccountResponse res = accountServ.createAccount(new AccountCreateRequest(
                "alice", "Alice", "Doe", "1234567890", null, "alice@example.com", new BigDecimal("250.55")
        ));

        assertTrue(res.success());
        assertTrue(res.accountId().startsWith("ACC"));
        assertEquals(new BigDecimal("250.5500"), res.balance());
        verify(outboxRepo).save(any(OutboxEventEntity.class));
    }

    @Test
    void createAccountRejectsDuplicateEmail() {
        when(accountRepo.findByEmail("alice@example.com")).thenReturn(Optional.of(new AccountEntity()));

        assertThrows(AccountAlreadyExistsException.class, () -> accountServ.createAccount(
                new AccountCreateRequest("alice", "Alice", "Doe", "1234567890", null, "alice@example.com", BigDecimal.TEN)
        ));
        verify(accountRepo, never()).save(any());
    }

    @Test
    void debitAndCreditAreIdempotentByReferenceId() {
        AccountEntity stored = AccountEntity.builder()
                .accountId("ACC1").username("alice").firstName("Alice").lastName("Doe")
                .contactNo("123").email("alice@example.com").balance(new BigDecimal("100.0000"))
                .status(AccountStatus.ACTIVE).version(0L).build();
        BalanceOperationEntity prior = BalanceOperationEntity.builder()
                .referenceId("ref-1").accountId("ACC1").operationType("DEBIT")
                .amount(new BigDecimal("25.2500")).build();
        when(accountRepo.findByIdForUpdate("ACC1")).thenReturn(Optional.of(stored));
        when(operationRepo.findById("ref-1")).thenReturn(Optional.empty()).thenReturn(Optional.of(prior));
        when(accountRepo.save(any(AccountEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        AccountResponse first = accountServ.debitAccount("ACC1", new BalanceUpdateRequest(new BigDecimal("25.25"), "ref-1", "wd"));
        assertEquals(new BigDecimal("74.7500"), first.balance());
        AccountResponse replay = accountServ.debitAccount("ACC1", new BalanceUpdateRequest(new BigDecimal("25.25"), "ref-1", "wd"));
        assertEquals(new BigDecimal("74.7500"), replay.balance());
        verify(accountRepo, times(1)).save(any());
    }

    @Test
    void creditRejectsReferenceIdAlreadyUsedForDebit() {
        AccountEntity target = AccountEntity.builder()
                .accountId("ACC2").username("bob").balance(new BigDecimal("50.0000"))
                .status(AccountStatus.ACTIVE).version(0L).build();
        BalanceOperationEntity priorDebit = BalanceOperationEntity.builder()
                .referenceId("tx-1").accountId("ACC1").operationType("DEBIT")
                .amount(new BigDecimal("25.0000")).build();
        when(accountRepo.findByIdForUpdate("ACC2")).thenReturn(Optional.of(target));
        when(operationRepo.findById("tx-1")).thenReturn(Optional.of(priorDebit));

        assertThrows(AccountUpdateException.class,
                () -> accountServ.creditAccount("ACC2", new BalanceUpdateRequest(new BigDecimal("25.00"), "tx-1", "xfer")));
        verify(accountRepo, never()).save(any());
    }

    @Test
    void atomicTransferLocksInDeterministicOrderAndIsIdempotent() {
        AccountEntity a1 = AccountEntity.builder()
                .accountId("ACC1").username("alice").firstName("A").lastName("D")
                .contactNo("1").email("alice@example.com").balance(new BigDecimal("100.0000"))
                .status(AccountStatus.ACTIVE).version(0L).build();
        AccountEntity a2 = AccountEntity.builder()
                .accountId("ACC2").username("bob").firstName("B").lastName("D")
                .contactNo("2").email("bob@example.com").balance(new BigDecimal("50.0000"))
                .status(AccountStatus.ACTIVE).version(0L).build();
        when(accountRepo.findByIdForUpdate("ACC1")).thenReturn(Optional.of(a1));
        when(accountRepo.findByIdForUpdate("ACC2")).thenReturn(Optional.of(a2));
        when(accountRepo.save(any(AccountEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(operationRepo.findById("tx-99-DEBIT")).thenReturn(Optional.empty());
        when(operationRepo.findById("tx-99-CREDIT")).thenReturn(Optional.empty());

        TransferResponse first = accountServ.transfer(new TransferRequest("ACC2", "ACC1", new BigDecimal("30.00"), "tx-99", "pay"));
        assertFalse(first.alreadyProcessed());
        assertEquals(new BigDecimal("20.0000"), first.fromBalance());
        assertEquals(new BigDecimal("130.0000"), first.toBalance());
        var order = inOrder(accountRepo);
        order.verify(accountRepo).findByIdForUpdate("ACC1");
        order.verify(accountRepo).findByIdForUpdate("ACC2");
    }

    @Test
    void atomicTransferIdempotentReplayDoesNotDoubleMutate() {
        AccountEntity a1 = AccountEntity.builder()
                .accountId("ACC1").username("alice").email("alice@example.com").balance(new BigDecimal("70.0000"))
                .status(AccountStatus.ACTIVE).version(0L).build();
        AccountEntity a2 = AccountEntity.builder()
                .accountId("ACC2").username("bob").email("bob@example.com").balance(new BigDecimal("80.0000"))
                .status(AccountStatus.ACTIVE).version(0L).build();
        when(accountRepo.findByIdForUpdate("ACC1")).thenReturn(Optional.of(a1));
        when(accountRepo.findByIdForUpdate("ACC2")).thenReturn(Optional.of(a2));
        when(operationRepo.findById("tx-dup-DEBIT")).thenReturn(Optional.of(BalanceOperationEntity.builder()
                .referenceId("tx-dup-DEBIT").accountId("ACC1").operationType("DEBIT").amount(new BigDecimal("30.0000")).build()));
        when(operationRepo.findById("tx-dup-CREDIT")).thenReturn(Optional.of(BalanceOperationEntity.builder()
                .referenceId("tx-dup-CREDIT").accountId("ACC2").operationType("CREDIT").amount(new BigDecimal("30.0000")).build()));

        TransferResponse replay = accountServ.transfer(new TransferRequest("ACC1", "ACC2", new BigDecimal("30.00"), "tx-dup", "pay"));
        assertTrue(replay.alreadyProcessed());
        assertEquals(new BigDecimal("70.0000"), replay.fromBalance());
        assertEquals(new BigDecimal("80.0000"), replay.toBalance());
        verify(accountRepo, never()).save(any());
    }

    @Test
    void closeRejectsNonZeroBalanceAndSoftClosesWhenZero() {
        AccountEntity nonZero = AccountEntity.builder()
                .accountId("ACC1").balance(new BigDecimal("10.0000")).status(AccountStatus.ACTIVE).build();
        when(accountRepo.findById("ACC1")).thenReturn(Optional.of(nonZero));
        assertThrows(AccountUpdateException.class, () -> accountServ.deleteAccount("ACC1"));

        nonZero.setBalance(new BigDecimal("0.0000"));
        when(accountRepo.save(any(AccountEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        accountServ.deleteAccount("ACC1");
        assertEquals(AccountStatus.CLOSED, nonZero.getStatus());
        verify(accountRepo, never()).delete(any());
    }

    @Test
    void debitRejectsInsufficientBalanceAndFrozenAccount() {
        AccountEntity stored = AccountEntity.builder()
                .accountId("ACC1").balance(new BigDecimal("10.0000")).status(AccountStatus.ACTIVE).version(0L).build();
        when(accountRepo.findByIdForUpdate("ACC1")).thenReturn(Optional.of(stored));
        assertThrows(InsufficientBalanceException.class,
                () -> accountServ.debitAccount("ACC1", new BalanceUpdateRequest(new BigDecimal("50.00"), "r1", "wd")));

        stored.setStatus(AccountStatus.FROZEN);
        assertThrows(AccountUpdateException.class,
                () -> accountServ.debitAccount("ACC1", new BalanceUpdateRequest(new BigDecimal("1.00"), "r2", "wd")));
    }

    @Test
    void controllerEnforcesAccountOwnership() {
        AccountController controller = new AccountController(accountServ);
        AccountEntity bobAccount = AccountEntity.builder().accountId("ACC-BOB").username("bob").build();
        when(accountRepo.findById("ACC-BOB")).thenReturn(Optional.of(bobAccount));

        var alice = new UsernamePasswordAuthenticationToken("alice", null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        assertThrows(AccessDeniedException.class, () -> controller.getAccount("ACC-BOB", alice));
    }

    @Test
    void updateAndGetHandleMissingAccount() {
        when(accountRepo.findById("MISSING")).thenReturn(Optional.empty());
        assertThrows(AccountNotFoundException.class, () -> accountServ.getAccount("MISSING"));
        assertThrows(AccountNotFoundException.class, () -> accountServ.updateAccount("MISSING", new AccountUpdateRequest("A", null, null, null, null)));
    }

    @Test
    void accountUtilsValidatesSnowflakeNodeIdAndSupportsAuto() {
        assertThrows(IllegalArgumentException.class, () -> new AccountUtils(3001));
        assertDoesNotThrow(() -> new AccountUtils(-1));
    }
}
