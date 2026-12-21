package microbank.notification_service.repository;

import microbank.notification_service.entity.ProcessedNotificationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedNotificationRepo extends JpaRepository<ProcessedNotificationEntity, String> {
}
