package microbank.orchestrator_service.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import microbank.common.events.TransactionCompletedEvent;
import microbank.orchestrator_service.entity.OutboxEventEntity;
import microbank.orchestrator_service.repository.OutboxEventRepo;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {
    private final OutboxEventRepo outboxRepo;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Scheduled(fixedDelayString = "${microbank.outbox.poll-ms:2000}")
    @Transactional
    public void flushPending() {
        List<OutboxEventEntity> pending = outboxRepo.findTop50ByPublishedFalseOrderByCreatedAtAsc();
        for (OutboxEventEntity row : pending) {
            try {
                TransactionCompletedEvent payload = objectMapper.readValue(row.getPayloadJson(), TransactionCompletedEvent.class);
                kafkaTemplate.send(row.getTopic(), row.getEventKey(), payload).get();
                row.setPublished(true);
                row.setPublishedAt(Instant.now());
                outboxRepo.save(row);
            } catch (Exception ex) {
                log.warn("Failed to relay saga outbox eventId={}: {}", row.getEventId(), ex.getMessage());
            }
        }
    }
}
