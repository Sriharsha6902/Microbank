package microbank.accountservice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import microbank.accountservice.entity.OutboxEventEntity;
import microbank.accountservice.repository.OutboxEventRepo;
import microbank.common.events.AccountEvent;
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
                AccountEvent payload = objectMapper.readValue(row.getPayloadJson(), AccountEvent.class);
                kafkaTemplate.send(row.getTopic(), row.getEventKey(), payload).get();
                row.setPublished(true);
                row.setPublishedAt(Instant.now());
                outboxRepo.save(row);
            } catch (Exception ex) {
                log.warn("Failed to relay outbox eventId={}: {}", row.getEventId(), ex.getMessage());
            }
        }
    }
}
