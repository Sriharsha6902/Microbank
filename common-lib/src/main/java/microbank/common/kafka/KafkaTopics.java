package microbank.common.kafka;

public final class KafkaTopics {
    public static final String ACCOUNT_EVENTS = "account-events";
    public static final String TRANSACTION_EVENTS = "transaction-events";
    public static final String LEDGER_EVENTS = "ledger-events";
    public static final String LOAN_EVENTS = "loan-events";
    public static final String FRAUD_EVENTS = "fraud-events";

    private KafkaTopics() {
    }
}
