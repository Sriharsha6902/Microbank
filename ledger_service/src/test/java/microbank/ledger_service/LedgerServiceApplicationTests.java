package microbank.ledger_service;

import microbank.common.events.LedgerEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.ledger_service.data.LedgerEntity;
import microbank.ledger_service.data.dtos.LedgerResDto;
import microbank.ledger_service.data.enums.EntryType;
import microbank.ledger_service.repository.LedgerRepo;
import microbank.ledger_service.service.LedgerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LedgerServiceApplicationTests {

    @Mock
    private LedgerRepo ledgerRepo;
    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    private LedgerService ledgerService;

    @BeforeEach
    void setUp() {
        ledgerService = new LedgerService(ledgerRepo, kafkaTemplate, 5);
    }

    @Test
    void entryTypeValueIsInitialized() {
        assertEquals("DEBIT", EntryType.DEBIT.getValue());
        assertEquals("CREDIT", EntryType.CREDIT.getValue());
    }

    @Test
    void transferCompletedCreatesDoubleEntryAndEmitsLedgerEvents() {
        when(ledgerRepo.existsByTransactionIdAndAccountIdAndEntryType(any(), any(), any())).thenReturn(false);
        when(ledgerRepo.save(any(LedgerEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        TransactionCompletedEvent event = new TransactionCompletedEvent(
                "evt-1", "TXN-1", "REF-1", "TRANSFER", "SUCCESS",
                "ACC1", "ACC2", new BigDecimal("75.25"), "rent", "a@b.com", Instant.now()
        );

        List<LedgerResDto> entries = ledgerService.handleTransactionCompleted(event);
        assertEquals(2, entries.size());
        assertEquals(EntryType.DEBIT, entries.get(0).entryType());
        assertEquals("ACC1", entries.get(0).accountId());
        assertEquals(EntryType.CREDIT, entries.get(1).entryType());
        assertEquals("ACC2", entries.get(1).accountId());
        assertEquals(new BigDecimal("75.2500"), entries.get(0).amount());
        verify(kafkaTemplate, times(2)).send(eq(KafkaTopics.LEDGER_EVENTS), anyString(), any(LedgerEvent.class));
    }

    @Test
    void failedTransactionProducesNoLedgerEntries() {
        TransactionCompletedEvent event = new TransactionCompletedEvent(
                "evt-2", "TXN-2", "REF-2", "TRANSFER", "FAILED",
                "ACC1", "ACC2", new BigDecimal("10"), "bad", null, Instant.now()
        );
        assertTrue(ledgerService.handleTransactionCompleted(event).isEmpty());
        verifyNoInteractions(ledgerRepo, kafkaTemplate);
    }

    @Test
    void duplicateTransactionEventIsIdempotent() {
        when(ledgerRepo.existsByTransactionIdAndAccountIdAndEntryType("TXN-1", "ACC1", EntryType.DEBIT)).thenReturn(true);
        TransactionCompletedEvent event = new TransactionCompletedEvent(
                "evt-3", "TXN-1", "REF-1", "WITHDRAWAL", "SUCCESS",
                "ACC1", null, new BigDecimal("10"), "atm", null, Instant.now()
        );
        assertTrue(ledgerService.handleTransactionCompleted(event).isEmpty());
        verify(ledgerRepo, never()).save(any());
        verifyNoInteractions(kafkaTemplate);
    }
}
