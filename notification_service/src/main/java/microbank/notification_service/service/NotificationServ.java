package microbank.notification_service.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import microbank.notification_service.dto.MailInfo;
import microbank.notification_service.entity.ProcessedNotificationEntity;
import microbank.notification_service.repository.ProcessedNotificationRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServ {
    private final JavaMailSender javaMailSender;
    private final ProcessedNotificationRepo processedRepo;
    private final ExecutorService mailExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @Value("${spring.mail.username:noreply@microbank.local}")
    private String fromAddress;

    @Transactional
    public boolean processEventNotification(String eventId, String topic, MailInfo mailInfo) {
        if (eventId != null && processedRepo.existsById(eventId)) {
            log.debug("Skipping duplicate notification eventId={} topic={}", eventId, topic);
            return false;
        }
        if (mailInfo == null || mailInfo.getSendTo() == null || mailInfo.getSendTo().isBlank()) {
            log.info("No recipient email for eventId={} topic={}; skipping email dispatch", eventId, topic);
            return false;
        }
        if (eventId != null) {
            processedRepo.save(ProcessedNotificationEntity.builder()
                    .eventId(eventId)
                    .topic(topic)
                    .recipient(mailInfo.getSendTo())
                    .subject(mailInfo.getSubject())
                    .processedAt(Instant.now())
                    .build());
        }
        sendEmail(mailInfo);
        return true;
    }

    public void sendEmail(MailInfo mailInfo) {
        MimeMessage mimeMessage = javaMailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, "UTF-8");
        try {
            helper.setTo(mailInfo.getSendTo());
            helper.setSubject(mailInfo.getSubject());
            helper.setFrom(fromAddress == null ? "noreply@microbank.local" : fromAddress);
            String body = mailInfo.getMessageText() == null ? "" : mailInfo.getMessageText();
            helper.setText(body, true);

            mailExecutor.submit(() -> {
                try {
                    javaMailSender.send(mimeMessage);
                    log.info("Notification email sent to={} subject={}", mailInfo.getSendTo(), mailInfo.getSubject());
                } catch (Exception sendEx) {
                    log.error("Failed sending notification email to={}: {}", mailInfo.getSendTo(), sendEx.getMessage());
                }
            });
        } catch (MessagingException e) {
            throw new IllegalStateException("Failed to compose notification email", e);
        }
    }
}
