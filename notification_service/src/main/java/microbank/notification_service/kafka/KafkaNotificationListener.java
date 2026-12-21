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
import org.springframework.web.util.HtmlUtils;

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
                .messageText("<p>Hello " + esc(event.fullName()) + ",</p><p>Event <b>" + esc(event.eventType())
                        + "</b> occurred for account <b>" + esc(event.accountId()) + "</b>.</p>")
                .build();
        notificationServ.processEventNotification(event.eventId(), KafkaTopics.ACCOUNT_EVENTS, mail);
    }

    @KafkaListener(topics = KafkaTopics.TRANSACTION_EVENTS, groupId = "${spring.kafka.consumer.group-id:notification-service}")
    public void transactionListener(TransactionCompletedEvent event) {
        if (event == null) return;
        MailInfo mail = MailInfo.builder()
                .sendTo(event.email())
                .subject("Transaction " + event.status() + ": " + event.transactionCode())
                .messageText("<p>Transaction <b>" + esc(event.transactionCode()) + "</b> (" + esc(event.transactionType())
                        + ") of amount <b>" + event.amount() + "</b> completed with status <b>"
                        + esc(event.status()) + "</b>.</p>")
                .build();
        notificationServ.processEventNotification(event.eventId(), KafkaTopics.TRANSACTION_EVENTS, mail);
    }

    @KafkaListener(topics = KafkaTopics.LEDGER_EVENTS, groupId = "${spring.kafka.consumer.group-id:notification-service}")
    public void ledgerListener(LedgerEvent event) {
        if (event == null) return;
        MailInfo mail = MailInfo.builder()
                .sendTo(event.email())
                .subject("Ledger " + event.entryType() + " Posted")
                .messageText("<p>Ledger entry <b>" + esc(event.ledgerEntryId()) + "</b> (" + esc(event.entryType())
                        + ") of <b>" + event.amount() + "</b> posted for account <b>"
                        + esc(event.accountId()) + "</b>.</p>")
                .build();
        notificationServ.processEventNotification(event.eventId(), KafkaTopics.LEDGER_EVENTS, mail);
    }

    @KafkaListener(topics = KafkaTopics.FRAUD_EVENTS, groupId = "${spring.kafka.consumer.group-id:notification-service}")
    public void fraudListener(FraudAlertEvent event) {
        if (event == null || !event.flagged()) return;
        MailInfo mail = MailInfo.builder()
                .sendTo(fraudAlertEmail == null ? "security@microbank.local" : fraudAlertEmail)
                .subject("Fraud Alert: TX " + event.transactionId())
                .messageText("<p>Transaction <b>" + esc(event.transactionId()) + "</b> flagged (score="
                        + event.riskScore() + "): " + esc(event.reason()) + "</p>")
                .build();
        notificationServ.processEventNotification(event.eventId(), KafkaTopics.FRAUD_EVENTS, mail);
    }

    @KafkaListener(topics = KafkaTopics.LOAN_EVENTS, groupId = "${spring.kafka.consumer.group-id:notification-service}")
    public void loanListener(LoanEvent event) {
        if (event == null) return;
        MailInfo mail = MailInfo.builder()
                .sendTo(event.email())
                .subject("Loan " + event.eventType())
                .messageText("<p>Loan <b>" + esc(event.loanId()) + "</b> status: <b>"
                        + esc(event.status()) + "</b> (amount: " + event.amount() + ").</p>")
                .build();
        notificationServ.processEventNotification(event.eventId(), KafkaTopics.LOAN_EVENTS, mail);
    }

    private String esc(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s);
    }
}
