package microbank.ledger_service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import microbank.common.events.LoanEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.ledger_service.data.LedgerEntity;
import microbank.ledger_service.data.OutboxEventEntity;
import microbank.ledger_service.data.dtos.LedgerResDto;
import microbank.ledger_service.data.enums.EntryType;
import microbank.ledger_service.repository.LedgerRepo;
import microbank.ledger_service.repository.OutboxEventRepo;
import microbank.ledger_service.service.LedgerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LedgerServiceApplicationTests {

    @Mock private LedgerRepo ledgerRepo;
    @Mock private OutboxEventRepo outboxRepo;

    private LedgerService ledgerService;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        ledgerService = new LedgerService(ledgerRepo, outboxRepo, mapper, 5);
    }

    @Test
    void entryTypeValueIsInitialized() {
        assertEquals("DEBIT", EntryType.DEBIT.getValue());
        assertEquals("CREDIT", EntryType.CREDIT.getValue());
    }

    @Test
    void transferCompletedCreatesDoubleEntryAndQueuesOutbox() {
        when(ledgerRepo.existsByTransactionIdAndAccountIdAndEntryType(any(), any(), any())).thenReturn(false);
        when(ledgerRepo.save(any(LedgerEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        TransactionCompletedEvent event = new TransactionCompletedEvent(
                "evt-1", "TXN-1", "REF-1", "TRANSFER", "SUCCESS",
                "ACC1", "ACC2", new BigDecimal("75.25"), "rent", "a@b.com", Instant.now()
        );

        List<LedgerResDto> entries = ledgerService.handleTransactionCompleted(event);
        assertEquals(2, entries.size());
        assertEquals(EntryType.DEBIT, entries.get(0).entryType());
        assertEquals(EntryType.CREDIT, entries.get(1).entryType());
        verify(outboxRepo, times(2)).save(any(OutboxEventEntity.class));
    }

    @Test
    void reversedTransactionRecordsDebitAndReversalCredit() {
        when(ledgerRepo.existsByTransactionIdAndAccountIdAndEntryType(any(), any(), any())).thenReturn(false);
        when(ledgerRepo.save(any(LedgerEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        TransactionCompletedEvent event = new TransactionCompletedEvent(
                "evt-rev", "TXN-9", "REF-9", "TRANSFER", "REVERSED",
                "ACC1", "ACC2", new BigDecimal("30"), "fail", "a@b.com", Instant.now()
        );
        List<LedgerResDto> entries = ledgerService.handleTransactionCompleted(event);
        assertEquals(2, entries.size());
        assertEquals(EntryType.DEBIT, entries.get(0).entryType());
        assertEquals(EntryType.CREDIT, entries.get(1).entryType());
        assertTrue(entries.get(1).transactionId().endsWith("-REV"));
    }

    @Test
    void loanDisbursementAndRepaymentRecordEntries() {
        when(ledgerRepo.existsByTransactionIdAndAccountIdAndEntryType(any(), any(), any())).thenReturn(false);
        when(ledgerRepo.save(any(LedgerEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        assertEquals(EntryType.CREDIT, ledgerService.handleLoanEvent(
                new LoanEvent("le1", "LOAN_DISBURSED", "LN-1", "ACC1", new BigDecimal("500"), "DISBURSED", "a@b.com", Instant.now())
        ).get(0).entryType());
        assertEquals(EntryType.DEBIT, ledgerService.handleLoanEvent(
                new LoanEvent("le2", "LOAN_REPAID", "LN-1", "ACC1", new BigDecimal("100"), "DISBURSED", "a@b.com", Instant.now())
        ).get(0).entryType());
    }

    @Test
    void failedTransactionProducesNoLedgerEntries() {
        TransactionCompletedEvent event = new TransactionCompletedEvent(
                "evt-2", "TXN-2", "REF-2", "TRANSFER", "FAILED",
                "ACC1", "ACC2", new BigDecimal("10"), "bad", null, Instant.now()
        );
        assertTrue(ledgerService.handleTransactionCompleted(event).isEmpty());
        verifyNoInteractions(ledgerRepo, outboxRepo);
    }
}
