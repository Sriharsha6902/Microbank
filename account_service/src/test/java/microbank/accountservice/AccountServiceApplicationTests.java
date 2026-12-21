package microbank.accountservice;

import microbank.accountservice.dtos.AccountCreateRequest;
import microbank.accountservice.dtos.AccountResponse;
import microbank.accountservice.dtos.AccountUpdateRequest;
import microbank.accountservice.dtos.BalanceUpdateRequest;
import microbank.accountservice.entity.AccountEntity;
import microbank.accountservice.exceptions.AccountAlreadyExistsException;
import microbank.accountservice.exceptions.AccountNotFoundException;
import microbank.accountservice.exceptions.InsufficientBalanceException;
import microbank.accountservice.repository.AccountRepo;
import microbank.accountservice.service.AccountServ;
import microbank.accountservice.util.AccountUtils;
import microbank.common.kafka.KafkaTopics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountServiceTests {

    @Mock
    private AccountRepo accountRepo;
    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    private AccountServ accountServ;

    @BeforeEach
    void setUp() {
        accountServ = new AccountServ(accountRepo, new AccountUtils(7), kafkaTemplate);
    }

    @Test
    void createAccountPersistsNormalizedBalanceAndEmitsEvent() {
        when(accountRepo.findByEmail("alice@example.com")).thenReturn(Optional.empty());
        when(accountRepo.findByUsername("alice")).thenReturn(Optional.empty());
        when(accountRepo.save(any(AccountEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        AccountResponse res = accountServ.createAccount(new AccountCreateRequest(
                "alice", "Alice", "Doe", "1234567890", null, "alice@example.com", new BigDecimal("250.55")
        ));

        assertTrue(res.success());
        assertTrue(res.accountId().startsWith("ACC"));
        assertEquals(new BigDecimal("250.5500"), res.balance());
        verify(kafkaTemplate).send(eq(KafkaTopics.ACCOUNT_EVENTS), eq(res.accountId()), any());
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
    void debitAndCreditUpdateBalanceWithScaleFour() {
        AccountEntity stored = AccountEntity.builder()
                .accountId("ACC1").username("alice").firstName("Alice").lastName("Doe")
                .contactNo("123").email("alice@example.com").balance(new BigDecimal("100.0000")).version(0L)
                .build();
        when(accountRepo.findById("ACC1")).thenReturn(Optional.of(stored));
        when(accountRepo.save(any(AccountEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        AccountResponse debited = accountServ.debitAccount("ACC1", new BalanceUpdateRequest(new BigDecimal("25.25"), "r1", "wd"));
        assertEquals(new BigDecimal("74.7500"), debited.balance());

        AccountResponse credited = accountServ.creditAccount("ACC1", new BalanceUpdateRequest(new BigDecimal("10.00"), "r2", "dep"));
        assertEquals(new BigDecimal("84.7500"), credited.balance());
    }

    @Test
    void debitRejectsInsufficientBalance() {
        AccountEntity stored = AccountEntity.builder()
                .accountId("ACC1").balance(new BigDecimal("10.0000")).version(0L).build();
        when(accountRepo.findById("ACC1")).thenReturn(Optional.of(stored));

        assertThrows(InsufficientBalanceException.class,
                () -> accountServ.debitAccount("ACC1", new BalanceUpdateRequest(new BigDecimal("50.00"), "r1", "wd")));
    }

    @Test
    void updateAndGetHandleMissingAccount() {
        when(accountRepo.findById("MISSING")).thenReturn(Optional.empty());
        assertThrows(AccountNotFoundException.class, () -> accountServ.getAccount("MISSING"));
        assertThrows(AccountNotFoundException.class, () -> accountServ.updateAccount("MISSING", new AccountUpdateRequest("A", null, null, null, null)));
    }

    @Test
    void accountUtilsValidatesSnowflakeNodeId() {
        assertThrows(IllegalArgumentException.class, () -> new AccountUtils(3001));
    }
}
