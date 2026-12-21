package microbank.notification_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "notification_events")
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ProcessedNotificationEntity {
    @Id
    @Column(name = "event_id", length = 128)
    private String eventId;

    @Column(name = "topic", nullable = false, length = 64)
    private String topic;

    @Column(name = "recipient", nullable = false, length = 255)
    private String recipient;

    @Column(name = "subject", nullable = false, length = 255)
    private String subject;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;
}
