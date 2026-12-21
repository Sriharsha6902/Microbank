package microbank.fraud_service.kafka;

import lombok.RequiredArgsConstructor;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.fraud_service.service.FraudDetectionService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class FraudKafkaListener {
    private final FraudDetectionService fraudService;

    @KafkaListener(topics = KafkaTopics.TRANSACTION_EVENTS, groupId = "${spring.kafka.consumer.group-id:fraud-service}")
    public void onTransaction(TransactionCompletedEvent event) {
        if (event == null || "FAILED".equalsIgnoreCase(event.status())) {
            return;
        }
        fraudService.evaluate(event);
    }
}
