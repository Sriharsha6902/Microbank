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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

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
    void transferUsesAtomicAccountEndpointEnrichesEmailAndQueuesOutbox() {
        when(transactionRepo.findByIdempotencyKey("idem-1")).thenReturn(Optional.empty());
        when(transactionRepo.save(any(TransactionEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(accountClient.transfer(eq("ACC1"), eq("ACC2"), eq(new BigDecimal("125.5000")), anyString(), eq("rent")))
                .thenReturn("alice@example.com");

        TransactionEntity tx = utils.mapFromDto(TransactionReqDto.builder()
                .fromAccountId("ACC1").toAccountId("ACC2")
                .amount(new BigDecimal("125.50")).transactionType(TransactionType.TRANSFER)
                .idempotencyKey("idem-1").description("rent").build());

        TransactionResDto res = service.transferAmount(tx);
        assertEquals(TransactionStatus.SUCCESS, res.getStatus());
        assertEquals(new BigDecimal("125.5000"), res.getAmount());
        verify(accountClient).transfer("ACC1", "ACC2", new BigDecimal("125.5000"), tx.getTransactionId(), "rent");

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepo).save(captor.capture());
        assertTrue(captor.getValue().getPayloadJson().contains("alice@example.com"));
        assertEquals("TRANSACTION_SUCCESS", captor.getValue().getEventType());
    }

    @Test
    void transferMarksFailedOnAtomicClientRejectionWithoutCompensation() {
        when(transactionRepo.findByIdempotencyKey("idem-2")).thenReturn(Optional.empty());
        when(transactionRepo.save(any(TransactionEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(HttpClientErrorException.create(HttpStatus.UNPROCESSABLE_ENTITY, "Unprocessable", null, null, null))
                .when(accountClient).transfer(eq("ACC1"), eq("ACC2"), any(), anyString(), any());

        TransactionEntity tx = utils.mapFromDto(TransactionReqDto.builder()
                .fromAccountId("ACC1").toAccountId("ACC2")
                .amount(new BigDecimal("40")).transactionType(TransactionType.TRANSFER)
                .idempotencyKey("idem-2").build());

        assertThrows(TransactionProcessingException.class, () -> service.transferAmount(tx));
        assertEquals(TransactionStatus.FAILED, tx.getStatus());
        verify(outboxRepo).save(any(OutboxEventEntity.class));
        verify(accountClient, never()).credit(any(), any(), any(), any());
    }

    @Test
    void transferHandlesConcurrentIdempotencyKeyRaceGracefully() {
        TransactionEntity winner = TransactionEntity.builder()
                .transactionId("TXN-WIN").transactionCode("REF-WIN")
                .transactionType(TransactionType.TRANSFER).status(TransactionStatus.SUCCESS)
                .fromAccountId("ACC1").toAccountId("ACC2").amount(new BigDecimal("10.0000"))
                .createdAt(Instant.now()).build();
        when(transactionRepo.findByIdempotencyKey("race-key"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(transactionRepo.save(any(TransactionEntity.class)))
                .thenThrow(new DataIntegrityViolationException("uk_idempotency"));

        TransactionEntity tx = utils.mapFromDto(TransactionReqDto.builder()
                .fromAccountId("ACC1").toAccountId("ACC2")
                .amount(new BigDecimal("10")).transactionType(TransactionType.TRANSFER)
                .idempotencyKey("race-key").build());

        TransactionResDto res = service.transferAmount(tx);
        assertEquals("REF-WIN", res.getTransactionReference());
        verifyNoInteractions(accountClient, outboxRepo);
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
