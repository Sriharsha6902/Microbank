package microbank.notification_service;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import microbank.common.events.AccountEvent;
import microbank.common.events.FraudAlertEvent;
import microbank.common.events.LedgerEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.notification_service.dto.MailInfo;
import microbank.notification_service.kafka.KafkaNotificationListener;
import microbank.notification_service.repository.ProcessedNotificationRepo;
import microbank.notification_service.service.NotificationServ;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.javamail.JavaMailSender;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceApplicationTests {

    @Mock
    private JavaMailSender javaMailSender;
    @Mock
    private ProcessedNotificationRepo processedRepo;

    private NotificationServ notificationServ;
    private KafkaNotificationListener listener;

    @BeforeEach
    void setUp() {
        notificationServ = new NotificationServ(javaMailSender, processedRepo);
        listener = new KafkaNotificationListener(notificationServ);
    }

    @Test
    void duplicateEventIdIsSkipped() {
        when(processedRepo.existsById("evt-dup")).thenReturn(true);
        boolean sent = notificationServ.processEventNotification("evt-dup", KafkaTopics.LEDGER_EVENTS,
                MailInfo.builder().sendTo("a@b.com").subject("Sub").messageText("Body").build());
        assertFalse(sent);
        verify(processedRepo, never()).save(any());
        verifyNoInteractions(javaMailSender);
    }

    @Test
    void accountAndLedgerEventsDispatchNotifications() {
        when(processedRepo.existsById(any())).thenReturn(false);
        when(javaMailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));

        listener.accountListener(new AccountEvent("e1", "ACCOUNT_CREATED", "ACC1", "alice",
                "alice@example.com", "Alice Doe", Instant.now()));
        listener.ledgerListener(new LedgerEvent("e2", "LDG1", "TX1", "ACC1", "DEBIT",
                new BigDecimal("12.0000"), "coffee", "alice@example.com", Instant.now()));

        verify(processedRepo, times(2)).save(any());
    }

    @Test
    void unflaggedFraudEventIsIgnored() {
        listener.fraudListener(new FraudAlertEvent("f1", "TX1", "ACC1", "ACC2",
                BigDecimal.TEN, 5, "OK", false, Instant.now()));
        verifyNoInteractions(processedRepo, javaMailSender);
    }

    @Test
    void missingRecipientEmailSkipsDispatch() {
        when(processedRepo.existsById("e-null")).thenReturn(false);
        assertFalse(notificationServ.processEventNotification("e-null", KafkaTopics.TRANSACTION_EVENTS,
                MailInfo.builder().sendTo(null).subject("Tx").messageText("Body").build()));
        verifyNoInteractions(javaMailSender);
    }
}
