package microbank.transaction_service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import microbank.transaction_service.client.AccountServiceClient;
import microbank.transaction_service.dto.TransactionReqDto;
import microbank.transaction_service.dto.TransactionResDto;
import microbank.transaction_service.entity.OutboxEventEntity;
import microbank.transaction_service.entity.TransactionEntity;
import microbank.transaction_service.enums.TransactionStatus;
import microbank.transaction_service.enums.TransactionType;
import microbank.transaction_service.exceptions.TransactionProcessingException;
import microbank.transaction_service.repository.OutboxEventRepo;
import microbank.transaction_service.repository.TransactionRepo;
import microbank.transaction_service.service.TransactionService;
import microbank.transaction_service.util.TransactionUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransactionServiceApplicationTests {

    @Mock private TransactionRepo transactionRepo;
    @Mock private OutboxEventRepo outboxRepo;
    @Mock private AccountServiceClient accountClient;

    private TransactionUtils utils;
    private TransactionService service;

    @BeforeEach
    void setUp() {
        utils = new TransactionUtils(2);
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        service = new TransactionService(transactionRepo, outboxRepo, utils, accountClient, mapper, null);
    }

    @Test
    void transferDebitsCreditsEnrichesEmailAndQueuesOutbox() {
        when(transactionRepo.findByIdempotencyKey("idem-1")).thenReturn(Optional.empty());
        when(transactionRepo.save(any(TransactionEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(accountClient.fetchAccountEmail("ACC1")).thenReturn("alice@example.com");

        TransactionEntity tx = utils.mapFromDto(TransactionReqDto.builder()
                .fromAccountId("ACC1").toAccountId("ACC2")
                .amount(new BigDecimal("125.50")).transactionType(TransactionType.TRANSFER)
                .idempotencyKey("idem-1").description("rent").build());

        TransactionResDto res = service.transferAmount(tx);
        assertEquals(TransactionStatus.SUCCESS, res.getStatus());
        assertEquals(new BigDecimal("125.5000"), res.getAmount());
        verify(accountClient).debit("ACC1", new BigDecimal("125.5000"), tx.getTransactionId() + "-DEBIT", "rent");
        verify(accountClient).credit("ACC2", new BigDecimal("125.5000"), tx.getTransactionId() + "-CREDIT", "rent");

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepo).save(captor.capture());
        assertTrue(captor.getValue().getPayloadJson().contains("alice@example.com"));
        assertEquals("TRANSACTION_SUCCESS", captor.getValue().getEventType());
    }

    @Test
    void transferCompensatesOnCreditFailure() {
        when(transactionRepo.findByIdempotencyKey("idem-2")).thenReturn(Optional.empty());
        when(transactionRepo.save(any(TransactionEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new RuntimeException("credit failed")).when(accountClient)
                .credit(eq("ACC2"), any(), any(), any());

        TransactionEntity tx = utils.mapFromDto(TransactionReqDto.builder()
                .fromAccountId("ACC1").toAccountId("ACC2")
                .amount(new BigDecimal("40")).transactionType(TransactionType.TRANSFER)
                .idempotencyKey("idem-2").build());

        assertThrows(TransactionProcessingException.class, () -> service.transferAmount(tx));
        verify(accountClient).credit(eq("ACC1"), eq(new BigDecimal("40.0000")), contains("-REV"), any());
        assertEquals(TransactionStatus.REVERSED, tx.getStatus());
        verify(outboxRepo).save(any(OutboxEventEntity.class));
    }

    @Test
    void duplicateIdempotencyKeyReturnsExistingWithoutSideEffects() {
        TransactionEntity prior = TransactionEntity.builder()
                .transactionId("TXN-OLD").transactionCode("REF-OLD")
                .transactionType(TransactionType.DEPOSIT).status(TransactionStatus.SUCCESS)
                .toAccountId("ACC1").amount(new BigDecimal("50.0000")).createdAt(Instant.now()).build();
        when(transactionRepo.findByIdempotencyKey("dup")).thenReturn(Optional.of(prior));

        TransactionEntity tx = utils.mapFromDto(TransactionReqDto.builder()
                .toAccountId("ACC1").amount(new BigDecimal("50")).transactionType(TransactionType.DEPOSIT)
                .idempotencyKey("dup").build());

        TransactionResDto res = service.depositAmount(tx);
        assertEquals("REF-OLD", res.getTransactionReference());
        verifyNoInteractions(accountClient, outboxRepo);
    }

    @Test
    void transactionUtilsValidatesSnowflakeNodeIdAndSupportsAuto() {
        assertThrows(IllegalArgumentException.class, () -> new TransactionUtils(3002));
        assertDoesNotThrow(() -> new TransactionUtils(-1));
    }
}
