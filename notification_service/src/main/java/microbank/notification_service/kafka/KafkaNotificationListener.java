package microbank.notification_service.kafka;

import lombok.RequiredArgsConstructor;
import microbank.common.events.AccountEvent;
import microbank.common.events.FraudAlertEvent;
import microbank.common.events.LedgerEvent;
import microbank.common.events.LoanEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.notification_service.dto.MailInfo;
import microbank.notification_service.service.NotificationServ;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class KafkaNotificationListener {

    private final NotificationServ notificationServ;

    @Value("${microbank.alerts.fraud-email:security@microbank.local}")
    private String fraudAlertEmail;

    @KafkaListener(topics = KafkaTopics.ACCOUNT_EVENTS, groupId = "${spring.kafka.consumer.group-id:notification-service}")
    public void accountListener(AccountEvent event) {
        if (event == null) return;
        MailInfo mail = MailInfo.builder()
                .sendTo(event.email())
                .subject("Account Update: " + event.eventType())
                .messageText("<p>Hello " + safe(event.fullName()) + ",</p><p>Event <b>" + safe(event.eventType())
                        + "</b> occurred for account <b>" + safe(event.accountId()) + "</b>.</p>")
                .build();
        notificationServ.processEventNotification(event.eventId(), KafkaTopics.ACCOUNT_EVENTS, mail);
    }

    @KafkaListener(topics = KafkaTopics.TRANSACTION_EVENTS, groupId = "${spring.kafka.consumer.group-id:notification-service}")
    public void transactionListener(TransactionCompletedEvent event) {
        if (event == null) return;
        MailInfo mail = MailInfo.builder()
                .sendTo(event.email())
                .subject("Transaction " + event.status() + ": " + event.transactionCode())
                .messageText("<p>Transaction <b>" + safe(event.transactionCode()) + "</b> (" + safe(event.transactionType())
                        + ") of amount <b>" + event.amount() + "</b> completed with status <b>"
                        + safe(event.status()) + "</b>.</p>")
                .build();
        notificationServ.processEventNotification(event.eventId(), KafkaTopics.TRANSACTION_EVENTS, mail);
    }

    @KafkaListener(topics = KafkaTopics.LEDGER_EVENTS, groupId = "${spring.kafka.consumer.group-id:notification-service}")
    public void ledgerListener(LedgerEvent event) {
        if (event == null) return;
        MailInfo mail = MailInfo.builder()
                .sendTo(event.email())
                .subject("Ledger " + event.entryType() + " Posted")
                .messageText("<p>Ledger entry <b>" + safe(event.ledgerEntryId()) + "</b> (" + safe(event.entryType())
                        + ") of <b>" + event.amount() + "</b> posted for account <b>"
                        + safe(event.accountId()) + "</b>.</p>")
                .build();
        notificationServ.processEventNotification(event.eventId(), KafkaTopics.LEDGER_EVENTS, mail);
    }

    @KafkaListener(topics = KafkaTopics.FRAUD_EVENTS, groupId = "${spring.kafka.consumer.group-id:notification-service}")
    public void fraudListener(FraudAlertEvent event) {
        if (event == null || !event.flagged()) return;
        MailInfo mail = MailInfo.builder()
                .sendTo(fraudAlertEmail == null ? "security@microbank.local" : fraudAlertEmail)
                .subject("Fraud Alert: TX " + event.transactionId())
                .messageText("<p>Transaction <b>" + safe(event.transactionId()) + "</b> flagged (score="
                        + event.riskScore() + "): " + safe(event.reason()) + "</p>")
                .build();
        notificationServ.processEventNotification(event.eventId(), KafkaTopics.FRAUD_EVENTS, mail);
    }

    @KafkaListener(topics = KafkaTopics.LOAN_EVENTS, groupId = "${spring.kafka.consumer.group-id:notification-service}")
    public void loanListener(LoanEvent event) {
        if (event == null) return;
        MailInfo mail = MailInfo.builder()
                .sendTo(null)
                .subject("Loan " + event.eventType())
                .messageText("<p>Loan " + safe(event.loanId()) + " status: " + safe(event.status()) + "</p>")
                .build();
        notificationServ.processEventNotification(event.eventId(), KafkaTopics.LOAN_EVENTS, mail);
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }
}
