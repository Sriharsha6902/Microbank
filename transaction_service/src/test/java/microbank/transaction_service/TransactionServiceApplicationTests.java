package microbank.transaction_service;

import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.transaction_service.client.AccountServiceClient;
import microbank.transaction_service.dto.TransactionReqDto;
import microbank.transaction_service.dto.TransactionResDto;
import microbank.transaction_service.entity.TransactionEntity;
import microbank.transaction_service.enums.TransactionStatus;
import microbank.transaction_service.enums.TransactionType;
import microbank.transaction_service.exceptions.TransactionProcessingException;
import microbank.transaction_service.repository.TransactionRepo;
import microbank.transaction_service.service.TransactionService;
import microbank.transaction_service.util.TransactionUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransactionServiceApplicationTests {

    @Mock
    private TransactionRepo transactionRepo;
    @Mock
    private AccountServiceClient accountClient;
    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    private TransactionUtils utils;
    private TransactionService service;

    @BeforeEach
    void setUp() {
        utils = new TransactionUtils(2);
        service = new TransactionService(transactionRepo, utils, accountClient, kafkaTemplate);
    }

    @Test
    void transferDebitsCreditsAndPublishesCompletedEvent() {
        when(transactionRepo.findByIdempotencyKey("idem-1")).thenReturn(Optional.empty());
        when(transactionRepo.save(any(TransactionEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        TransactionEntity tx = utils.mapFromDto(TransactionReqDto.builder()
                .fromAccountId("ACC1").toAccountId("ACC2")
                .amount(new BigDecimal("125.50")).transactionType(TransactionType.TRANSFER)
                .idempotencyKey("idem-1").description("rent").build());

        TransactionResDto res = service.transferAmount(tx);
        assertEquals(TransactionStatus.SUCCESS, res.getStatus());
        assertEquals(new BigDecimal("125.5000"), res.getAmount());
        verify(accountClient).debit("ACC1", new BigDecimal("125.5000"), tx.getTransactionId(), "rent");
        verify(accountClient).credit("ACC2", new BigDecimal("125.5000"), tx.getTransactionId(), "rent");

        ArgumentCaptor<TransactionCompletedEvent> eventCaptor = ArgumentCaptor.forClass(TransactionCompletedEvent.class);
        verify(kafkaTemplate).send(eq(KafkaTopics.TRANSACTION_EVENTS), eq(tx.getTransactionId()), eventCaptor.capture());
        assertEquals("SUCCESS", eventCaptor.getValue().status());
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
        verifyNoInteractions(accountClient, kafkaTemplate);
    }

    @Test
    void transactionUtilsValidatesSnowflakeNodeId() {
        assertThrows(IllegalArgumentException.class, () -> new TransactionUtils(3002));
    }
}
