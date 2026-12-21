package microbank.ledger_service.kafka;

import lombok.RequiredArgsConstructor;
import microbank.common.events.LoanEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.ledger_service.service.LedgerService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class LedgerKafkaListener {
    private final LedgerService ledgerService;

    @KafkaListener(topics = KafkaTopics.TRANSACTION_EVENTS, groupId = "${spring.kafka.consumer.group-id:ledger-service}")
    public void onTransactionCompleted(TransactionCompletedEvent event) {
        ledgerService.handleTransactionCompleted(event);
    }

    @KafkaListener(topics = KafkaTopics.LOAN_EVENTS, groupId = "${spring.kafka.consumer.group-id:ledger-service}")
    public void onLoanEvent(LoanEvent event) {
        ledgerService.handleLoanEvent(event);
    }
}
