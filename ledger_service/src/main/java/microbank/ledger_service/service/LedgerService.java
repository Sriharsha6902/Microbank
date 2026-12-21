package microbank.ledger_service.service;

import microbank.common.events.LedgerEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import microbank.common.util.SnowFlakeGen;
import microbank.ledger_service.data.LedgerEntity;
import microbank.ledger_service.data.dtos.LedgerReqDto;
import microbank.ledger_service.data.dtos.LedgerResDto;
import microbank.ledger_service.data.enums.EntryType;
import microbank.ledger_service.repository.LedgerRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class LedgerService {
    private final LedgerRepo ledgerRepo;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final SnowFlakeGen idGen;

    public LedgerService(LedgerRepo ledgerRepo,
                         KafkaTemplate<String, Object> kafkaTemplate,
                         @Value("${snowflake.node-id:5}") long nodeId) {
        this.ledgerRepo = ledgerRepo;
        this.kafkaTemplate = kafkaTemplate;
        this.idGen = new SnowFlakeGen(nodeId);
    }

    @Transactional
    public LedgerResDto recordEntry(LedgerReqDto req) {
        if (ledgerRepo.existsByTransactionIdAndAccountIdAndEntryType(req.transactionId(), req.accountId(), req.entryType())) {
            return ledgerRepo.findByTransactionIdOrderByEntryAtAsc(req.transactionId()).stream()
                    .filter(e -> e.getAccountId().equals(req.accountId()) && e.getEntryType() == req.entryType())
                    .findFirst()
                    .map(this::toDto)
                    .orElseThrow();
        }
        LedgerEntity saved = saveEntry(req.accountId(), req.transactionId(), req.entryType(),
                req.amount(), req.description(), req.email());
        return toDto(saved);
    }

    @Transactional
    public List<LedgerResDto> handleTransactionCompleted(TransactionCompletedEvent event) {
        if (event == null || !"SUCCESS".equalsIgnoreCase(event.status())) {
            return List.of();
        }
        String desc = (event.description() == null || event.description().isBlank())
                ? event.transactionType() + " " + event.transactionCode()
                : event.description();
        List<LedgerResDto> created = new ArrayList<>();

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
            default -> {
                // Unknown transaction type ignored safely
            }
        }
        return created;
    }

    @Transactional(readOnly = true)
    public List<LedgerResDto> getEntriesForAccount(String accountId) {
        return ledgerRepo.findByAccountIdOrderByEntryAtDesc(accountId).stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<LedgerResDto> getEntriesForTransaction(String transactionId) {
        return ledgerRepo.findByTransactionIdOrderByEntryAtAsc(transactionId).stream().map(this::toDto).toList();
    }

    private void recordIfAbsent(String accountId, String txId, EntryType type, BigDecimal amount,
                                String desc, String email, List<LedgerResDto> collector) {
        if (ledgerRepo.existsByTransactionIdAndAccountIdAndEntryType(txId, accountId, type)) {
            return;
        }
        collector.add(toDto(saveEntry(accountId, txId, type, amount, desc, email)));
    }

    private LedgerEntity saveEntry(String accountId, String txId, EntryType type,
                                   BigDecimal amount, String desc, String email) {
        BigDecimal scaled = MoneyUtils.requirePositive(amount);
        Instant now = Instant.now();
        LedgerEntity entity = LedgerEntity.builder()
                .ledgerEntryId("LDG-" + idGen.createEntityId())
                .accountId(accountId)
                .transactionId(txId)
                .entryType(type)
                .amount(scaled)
                .description(desc)
                .entryAt(now)
                .build();
        LedgerEntity saved = ledgerRepo.save(entity);
        publishAfterCommit(saved, email);
        return saved;
    }

    private void publishAfterCommit(LedgerEntity entry, String email) {
        LedgerEvent event = new LedgerEvent(
                UUID.randomUUID().toString(),
                entry.getLedgerEntryId(),
                entry.getTransactionId(),
                entry.getAccountId(),
                entry.getEntryType().getValue(),
                entry.getAmount(),
                entry.getDescription(),
                email,
                entry.getEntryAt()
        );
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    kafkaTemplate.send(KafkaTopics.LEDGER_EVENTS, entry.getAccountId(), event);
                }
            });
        } else {
            kafkaTemplate.send(KafkaTopics.LEDGER_EVENTS, entry.getAccountId(), event);
        }
    }

    private LedgerResDto toDto(LedgerEntity e) {
        return new LedgerResDto(
                e.getLedgerEntryId(),
                e.getAccountId(),
                e.getTransactionId(),
                e.getEntryType(),
                e.getAmount(),
                e.getDescription(),
                e.getEntryAt()
        );
    }
}
