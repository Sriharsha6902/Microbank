package microbank.common;

import microbank.common.enums.CommonEnums;
import microbank.common.events.AccountEvent;
import microbank.common.events.FraudAlertEvent;
import microbank.common.events.LedgerEvent;
import microbank.common.events.LoanEvent;
import microbank.common.events.TransactionCompletedEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.security.InternalAuthSigner;
import microbank.common.util.MoneyUtils;
import microbank.common.util.SnowFlakeGen;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CommonLibTests {

    @Test
    void snowFlakeGenProducesUniqueIds() {
        SnowFlakeGen gen = new SnowFlakeGen(1);
        Set<Long> ids = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            assertTrue(ids.add(gen.createEntityId()));
        }
    }

    @Test
    void snowFlakeGenRejectsInvalidNodeIdAndDerivesFromHost() {
        assertThrows(IllegalArgumentException.class, () -> new SnowFlakeGen(-1));
        assertThrows(IllegalArgumentException.class, () -> new SnowFlakeGen(SnowFlakeGen.MAX_NODE_ID + 1));
        assertDoesNotThrow(() -> new SnowFlakeGen(0));
        assertDoesNotThrow(() -> new SnowFlakeGen(SnowFlakeGen.MAX_NODE_ID));
        long a = SnowFlakeGen.resolveNodeId(-1, "account-service-pod-0");
        long b = SnowFlakeGen.resolveNodeId(-1, "account-service-pod-1");
        assertTrue(a >= 0 && a <= SnowFlakeGen.MAX_NODE_ID);
        assertTrue(b >= 0 && b <= SnowFlakeGen.MAX_NODE_ID);
        assertNotEquals(a, b);
    }

    @Test
    void internalAuthSignerVerifiesAndRejectsTampering() {
        InternalAuthSigner signer = new InternalAuthSigner(InternalAuthSigner.DEV_SECRET);
        String token = signer.sign("alice", "ROLE_USER", "gateway-service");
        Optional<InternalAuthSigner.Principal> ok = signer.verify(token);
        assertTrue(ok.isPresent());
        assertEquals("alice", ok.get().username());
        assertTrue(ok.get().hasRole("ROLE_USER"));
        assertFalse(ok.get().isAdmin());
        assertTrue(signer.verify(token + "x").isEmpty());
        InternalAuthSigner wrong = new InternalAuthSigner("different-secret-key-at-least-32-bytes-long!!!");
        assertTrue(wrong.verify(token).isEmpty());
    }

    @Test
    void moneyUtilsAppliesHalfEvenRoundingAndValidation() {
        assertEquals(new BigDecimal("10.1234"), MoneyUtils.normalize(new BigDecimal("10.12345")));
        assertEquals(new BigDecimal("10.1236"), MoneyUtils.normalize(new BigDecimal("10.12355")));
        assertEquals(new BigDecimal("100.0000"), MoneyUtils.requirePositive(new BigDecimal("100")));
        assertEquals(MoneyUtils.ZERO, MoneyUtils.requireNonNegative(BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> MoneyUtils.requirePositive(BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> MoneyUtils.requireNonNegative(new BigDecimal("-0.01")));
        assertThrows(IllegalArgumentException.class, () -> MoneyUtils.normalize(null));
    }

    @Test
    void commonTopicsAndEventsAreConsistent() {
        assertEquals(KafkaTopics.ACCOUNT_EVENTS, CommonEnums.ACCOUNT_TOPIC.getValue());
        assertEquals(KafkaTopics.TRANSACTION_EVENTS, CommonEnums.TRANSACTION_TOPIC.getValue());
        assertEquals(KafkaTopics.LEDGER_EVENTS, CommonEnums.LEDGER_TOPIC.getValue());
        assertEquals(KafkaTopics.LOAN_EVENTS, CommonEnums.LOAN_TOPIC.getValue());
        assertEquals(KafkaTopics.FRAUD_EVENTS, CommonEnums.FRAUD_TOPIC.getValue());

        Instant now = Instant.now();
        AccountEvent accountEvent = new AccountEvent("e1", "ACCOUNT_CREATED", "ACC1", "alice", "a@b.com", "Alice Doe", now);
        TransactionCompletedEvent txEvent = new TransactionCompletedEvent("e2", "TX1", "REF1", "TRANSFER", "SUCCESS",
                "ACC1", "ACC2", MoneyUtils.normalize(new BigDecimal("25.5")), "rent", "a@b.com", now);
        LedgerEvent ledgerEvent = new LedgerEvent("e3", "LDG1", "TX1", "ACC1", "DEBIT",
                MoneyUtils.normalize(new BigDecimal("25.5")), "rent", "a@b.com", now);
        LoanEvent loanEvent = new LoanEvent("e4", "LOAN_CREATED", "LN1", "ACC1",
                MoneyUtils.normalize(new BigDecimal("1000")), "PENDING", "a@b.com", now);
        FraudAlertEvent fraudEvent = new FraudAlertEvent("e5", "TX1", "ACC1", "ACC2",
                MoneyUtils.normalize(new BigDecimal("25.5")), 10, "LOW_RISK", false, now);

        assertEquals("ACC1", accountEvent.accountId());
        assertEquals("TX1", txEvent.transactionId());
        assertEquals("DEBIT", ledgerEvent.entryType());
        assertEquals("LN1", loanEvent.loanId());
        assertEquals("a@b.com", loanEvent.email());
        assertFalse(fraudEvent.flagged());
    }
}
