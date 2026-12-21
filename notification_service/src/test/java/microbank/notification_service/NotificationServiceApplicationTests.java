package microbank.notification_service;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import microbank.common.events.AccountEvent;
import microbank.common.events.FraudAlertEvent;
import microbank.common.events.LedgerEvent;
import microbank.common.events.LoanEvent;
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
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceApplicationTests {

    @Mock private JavaMailSender javaMailSender;
    @Mock private ProcessedNotificationRepo processedRepo;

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
    void smtpFailureDoesNotMarkEventProcessed() {
        when(processedRepo.existsById("e-fail")).thenReturn(false);
        when(javaMailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("SMTP down")).when(javaMailSender).send(any(MimeMessage.class));

        assertThrows(MailSendException.class, () -> notificationServ.processEventNotification(
                "e-fail", KafkaTopics.TRANSACTION_EVENTS,
                MailInfo.builder().sendTo("a@b.com").subject("Tx").messageText("Body").build()));
        verify(processedRepo, never()).save(any());
    }

    @Test
    void accountLedgerAndLoanEventsDispatchAndEscapeHtml() throws Exception {
        when(processedRepo.existsById(any())).thenReturn(false);
        MimeMessage captured = new MimeMessage(Session.getInstance(new Properties()));
        when(javaMailSender.createMimeMessage()).thenReturn(captured);

        listener.accountListener(new AccountEvent("e1", "ACCOUNT_CREATED", "ACC1", "alice",
                "alice@example.com", "<script>alert(1)</script>", Instant.now()));
        listener.ledgerListener(new LedgerEvent("e2", "LDG1", "TX1", "ACC1", "DEBIT",
                new BigDecimal("12.0000"), "coffee", "alice@example.com", Instant.now()));
        listener.loanListener(new LoanEvent("e3", "LOAN_DISBURSED", "LN1", "ACC1",
                new BigDecimal("1000.0000"), "DISBURSED", "alice@example.com", Instant.now()));

        verify(processedRepo, times(3)).save(any());
        assertFalse(captured.getContent().toString().contains("<script>"));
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
