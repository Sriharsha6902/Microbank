package microbank.orchestrator_service.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import microbank.common.events.TransactionCompletedEvent;
import microbank.orchestrator_service.entity.OutboxEventEntity;
import microbank.orchestrator_service.repository.OutboxEventRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {
    private static final int MAX_BATCHES_PER_TICK = 10;

    private final OutboxEventRepo outboxRepo;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    @Value("${microbank.outbox.batch-size:200}")
    private int batchSize;

    @Scheduled(fixedDelayString = "${microbank.outbox.poll-ms:100}")
    public void flushPending() {
        for (int i = 0; i < MAX_BATCHES_PER_TICK; i++) {
            Integer sent = txTemplate.execute(status -> flushBatch());
            if (sent == null || sent < batchSize) {
                break;
            }
        }
    }

    private int flushBatch() {
        List<OutboxEventEntity> pending = outboxRepo.claimPendingBatch(batchSize);
        if (pending.isEmpty()) {
            return 0;
        }
        List<OutboxEventEntity> sentRows = new ArrayList<>(pending.size());
        List<CompletableFuture<Void>> futures = new ArrayList<>(pending.size());
        for (OutboxEventEntity row : pending) {
            try {
                TransactionCompletedEvent payload = objectMapper.readValue(row.getPayloadJson(), TransactionCompletedEvent.class);
                CompletableFuture<Void> f = kafkaTemplate.send(row.getTopic(), row.getEventKey(), payload)
                        .orTimeout(3, TimeUnit.SECONDS)
                        .handle((res, ex) -> {
                            if (ex != null) {
                                log.warn("Failed to relay saga outbox eventId={}: {}", row.getEventId(), ex.getMessage());
                            } else {
                                synchronized (sentRows) {
                                    sentRows.add(row);
                                }
                            }
                            return null;
                        });
                futures.add(f);
            } catch (Exception ex) {
                log.warn("Failed to deserialize saga outbox eventId={}: {}", row.getEventId(), ex.getMessage());
            }
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        if (!sentRows.isEmpty()) {
            Instant now = Instant.now();
            for (OutboxEventEntity row : sentRows) {
                row.setPublished(true);
                row.setPublishedAt(now);
            }
            outboxRepo.saveAll(sentRows);
        }
        return pending.size();
    }
}
