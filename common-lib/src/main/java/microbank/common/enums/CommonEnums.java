package microbank.common.enums;

import lombok.Getter;

@Getter
public enum CommonEnums {
    ACCOUNT_CREATED("ACCOUNT_CREATED"),
    ACCOUNT_UPDATED("ACCOUNT_UPDATED"),
    ACCOUNT_DELETED("ACCOUNT_DELETED"),
    ACCOUNT_DEBITED("ACCOUNT_DEBITED"),
    ACCOUNT_CREDITED("ACCOUNT_CREDITED"),
    TRANSACTION_COMPLETED("TRANSACTION_COMPLETED"),
    LEDGER_POSTED("LEDGER_POSTED"),
    LOAN_CREATED("LOAN_CREATED"),
    LOAN_DISBURSED("LOAN_DISBURSED"),
    LOAN_REPAID("LOAN_REPAID"),
    FRAUD_ALERT("FRAUD_ALERT"),
    ACCOUNT_TOPIC("account-events"),
    TRANSACTION_TOPIC("transaction-events"),
    LEDGER_TOPIC("ledger-events"),
    LOAN_TOPIC("loan-events"),
    FRAUD_TOPIC("fraud-events");

    public final String value;

    CommonEnums(String value) {
        this.value = value;
    }
}
