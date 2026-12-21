package microbank.ledger_service.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import microbank.common.events.LedgerEvent;
import microbank.common.events.LoanEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import microbank.common.util.SnowFlakeGen;
import microbank.ledger_service.data.LedgerEntity;
import microbank.ledger_service.data.OutboxEventEntity;
import microbank.ledger_service.data.dtos.LedgerReqDto;
import microbank.ledger_service.data.dtos.LedgerResDto;
import microbank.ledger_service.data.enums.EntryType;
import microbank.ledger_service.repository.LedgerRepo;
import microbank.ledger_service.repository.OutboxEventRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class LedgerService {
    private final LedgerRepo ledgerRepo;
    private final OutboxEventRepo outboxRepo;
    private final ObjectMapper objectMapper;
    private final SnowFlakeGen idGen;

    public LedgerService(LedgerRepo ledgerRepo,
                         OutboxEventRepo outboxRepo,
                         ObjectMapper objectMapper,
                         @Value("${snowflake.node-id:-1}") long nodeId) {
        this.ledgerRepo = ledgerRepo;
        this.outboxRepo = outboxRepo;
        this.objectMapper = objectMapper;
        this.idGen = new SnowFlakeGen(SnowFlakeGen.resolveNodeId(nodeId, System.getenv("HOSTNAME")));
    }

    @Transactional
    public LedgerResDto recordEntry(LedgerReqDto req) {
        if (ledgerRepo.existsByTransactionIdAndAccountIdAndEntryType(req.transactionId(), req.accountId(), req.entryType())) {
            return findExisting(req.transactionId(), req.accountId(), req.entryType());
        }
        try {
            return toDto(saveEntry(req.accountId(), req.transactionId(), req.entryType(),
                    req.amount(), req.description(), req.email()));
        } catch (DataIntegrityViolationException ex) {
            return findExisting(req.transactionId(), req.accountId(), req.entryType());
        }
    }

    @Transactional
    public List<LedgerResDto> handleTransactionCompleted(TransactionCompletedEvent event) {
        if (event == null || event.status() == null) return List.of();
        String status = event.status().toUpperCase();
        String desc = (event.description() == null || event.description().isBlank())
                ? event.transactionType() + " " + event.transactionCode()
                : event.description();
        List<LedgerResDto> created = new ArrayList<>();

        if ("REVERSED".equals(status) && event.fromAccountId() != null) {
            recordIfAbsent(event.fromAccountId(), event.transactionId(), EntryType.DEBIT,
                    event.amount(), desc + " (original debit)", event.email(), created);
            recordIfAbsent(event.fromAccountId(), event.transactionId() + "-REV", EntryType.CREDIT,
                    event.amount(), desc + " (reversal refund)", event.email(), created);
            return created;
        }
        if (!"SUCCESS".equals(status)) {
            return List.of();
        }

        switch (event.transactionType()) {
            case "TRANSFER" -> {
                if (event.fromAccountId() != null) {
                    recordIfAbsent(event.fromAccountId(), event.transactionId(), EntryType.DEBIT,
                            event.amount(), desc, event.email(), created);
                }
                if (event.toAccountId() != null) {
                    recordIfAbsent(event.toAccountId(), event.transactionId(), EntryType.CREDIT,
                            event.amount(), desc, event.email(), created);
                }
            }
            case "WITHDRAWAL" -> {
                if (event.fromAccountId() != null) {
                    recordIfAbsent(event.fromAccountId(), event.transactionId(), EntryType.DEBIT,
                            event.amount(), desc, event.email(), created);
                }
            }
            case "DEPOSIT" -> {
                if (event.toAccountId() != null) {
                    recordIfAbsent(event.toAccountId(), event.transactionId(), EntryType.CREDIT,
                            event.amount(), desc, event.email(), created);
                }
            }
            default -> { }
        }
        return created;
    }

    @Transactional
    public List<LedgerResDto> handleLoanEvent(LoanEvent event) {
        if (event == null || event.eventType() == null || event.accountId() == null) return List.of();
        List<LedgerResDto> created = new ArrayList<>();
        switch (event.eventType()) {
            case "LOAN_DISBURSED" -> recordIfAbsent(event.accountId(), event.loanId() + "-DISB", EntryType.CREDIT,
                    event.amount(), "Loan disbursement " + event.loanId(), event.email(), created);
            case "LOAN_REPAID" -> recordIfAbsent(event.accountId(), event.eventId(), EntryType.DEBIT,
                    event.amount(), "Loan repayment " + event.loanId(), event.email(), created);
            default -> { }
        }
        return created;
    }

    @Transactional(readOnly = true)
    public List<LedgerResDto> getEntriesForAccount(String accountId) {
        return ledgerRepo.findByAccountIdOrderByEntryAtDesc(accountId).stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public Page<LedgerResDto> getEntriesForAccountPaged(String accountId, Pageable pageable) {
        return ledgerRepo.findByAccountIdOrderByEntryAtDesc(accountId, pageable).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public List<LedgerResDto> getEntriesForTransaction(String transactionId) {
        return ledgerRepo.findByTransactionIdOrderByEntryAtAsc(transactionId).stream().map(this::toDto).toList();
    }

    private LedgerResDto findExisting(String txId, String accountId, EntryType type) {
        return ledgerRepo.findByTransactionIdOrderByEntryAtAsc(txId).stream()
                .filter(e -> e.getAccountId().equals(accountId) && e.getEntryType() == type)
                .findFirst()
                .map(this::toDto)
                .orElseThrow(() -> new IllegalStateException("Concurrent ledger entry lookup failed"));
    }

    private void recordIfAbsent(String accountId, String txId, EntryType type, BigDecimal amount,
                                String desc, String email, List<LedgerResDto> collector) {
        if (ledgerRepo.existsByTransactionIdAndAccountIdAndEntryType(txId, accountId, type)) return;
        try {
            collector.add(toDto(saveEntry(accountId, txId, type, amount, desc, email)));
        } catch (DataIntegrityViolationException ex) {
            // Concurrent duplicate delivery safely absorbed
        }
    }

    private LedgerEntity saveEntry(String accountId, String txId, EntryType type,
                                   BigDecimal amount, String desc, String email) {
        BigDecimal scaled = MoneyUtils.requirePositive(amount);
        Instant now = Instant.now();
        LedgerEntity saved = ledgerRepo.save(LedgerEntity.builder()
                .ledgerEntryId("LDG-" + idGen.createEntityId())
                .accountId(accountId)
                .transactionId(txId)
                .entryType(type)
                .amount(scaled)
                .description(desc)
                .entryAt(now)
                .build());
        enqueueOutbox(saved, email);
        return saved;
    }

    private void enqueueOutbox(LedgerEntity entry, String email) {
        String eventId = UUID.randomUUID().toString();
        LedgerEvent event = new LedgerEvent(
                eventId,
                entry.getLedgerEntryId(),
                entry.getTransactionId(),
                entry.getAccountId(),
                entry.getEntryType().getValue(),
                entry.getAmount(),
                entry.getDescription(),
                email,
                entry.getEntryAt()
        );
        try {
            outboxRepo.save(OutboxEventEntity.builder()
                    .eventId(eventId)
                    .topic(KafkaTopics.LEDGER_EVENTS)
                    .eventKey(entry.getAccountId())
                    .eventType("LEDGER_" + entry.getEntryType().getValue())
                    .payloadJson(objectMapper.writeValueAsString(event))
                    .published(false)
                    .createdAt(entry.getEntryAt())
                    .build());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize ledger outbox event", ex);
        }
    }

    private LedgerResDto toDto(LedgerEntity e) {
        return new LedgerResDto(e.getLedgerEntryId(), e.getAccountId(), e.getTransactionId(),
                e.getEntryType(), e.getAmount(), e.getDescription(), e.getEntryAt());
    }
}
