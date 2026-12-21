package microbank.loadtest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Exact BigDecimal banking consistency invariant checker (zero floating-point drift).
 */
public final class InvariantChecker {

    private InvariantChecker() {
    }

    public static List<InvariantResult> check(Evidence evidence) {
        List<InvariantResult> results = new ArrayList<>();

        // 1. Money conservation: sum(before) == sum(after)
        BigDecimal totalBefore = sumBalances(evidence.balancesBefore());
        BigDecimal totalAfter = sumBalances(evidence.balancesAfter());
        boolean conservationOk = totalBefore.compareTo(totalAfter) == 0;
        results.add(new InvariantResult(
                "MONEY_CONSERVATION",
                conservationOk,
                totalBefore.toPlainString(),
                totalAfter.toPlainString(),
                conservationOk
                        ? "Sum of all seeded account balances is conserved exactly"
                        : "Balance drift detected: delta=" + totalAfter.subtract(totalBefore).toPlainString()
        ));

        // 2. No negative balances
        List<String> negatives = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> e : evidence.balancesAfter().entrySet()) {
            if (e.getValue().compareTo(BigDecimal.ZERO) < 0) {
                negatives.add(e.getKey() + "=" + e.getValue().toPlainString());
            }
        }
        results.add(new InvariantResult(
                "NO_NEGATIVE_BALANCES",
                negatives.isEmpty(),
                ">= 0.0000 for all accounts",
                negatives.isEmpty() ? "0 negative accounts" : String.join(", ", negatives),
                negatives.isEmpty() ? "No overdraft violations detected" : "Overdraft violation(s) detected"
        ));

        // 3. Idempotency + exact per-account balance reconciliation
        List<String> accountMismatches = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> e : evidence.balancesBefore().entrySet()) {
            String accId = e.getKey();
            BigDecimal expected = LoadTestConfig.money(e.getValue())
                    .add(evidence.expectedNetDeltaByAccount().getOrDefault(accId, BigDecimal.ZERO));
            BigDecimal actual = LoadTestConfig.money(evidence.balancesAfter().getOrDefault(accId, BigDecimal.ZERO));
            if (expected.compareTo(actual) != 0) {
                accountMismatches.add(accId + " expected=" + expected.toPlainString() + " actual=" + actual.toPlainString());
            }
        }
        boolean idempotencyOk = accountMismatches.isEmpty();
        results.add(new InvariantResult(
                "IDEMPOTENCY",
                idempotencyOk,
                "Exact per-account match across " + evidence.uniqueCommittedTransfers()
                        + " unique transfers (" + evidence.duplicateReplaysSent() + " replays sent)",
                idempotencyOk ? "0 mismatches" : accountMismatches.size() + " mismatch(es): " + String.join("; ", accountMismatches),
                idempotencyOk
                        ? "Every duplicate Idempotency-Key executed at most once with zero lost updates"
                        : "Duplicate execution or lost update detected on per-account reconciliation"
        ));

        // 4. Eventual consistency: ledger entries delta == 2 * unique committed transfers
        long expectedEntries = evidence.uniqueCommittedTransfers() * 2L;
        long actualEntries = evidence.ledgerEntriesAfter() - evidence.ledgerEntriesBefore();
        boolean ledgerOk = actualEntries == expectedEntries;
        results.add(new InvariantResult(
                "LEDGER_EVENTUAL_CONSISTENCY",
                ledgerOk,
                String.valueOf(expectedEntries),
                String.valueOf(actualEntries),
                ledgerOk
                        ? "Ledger debit/credit entries match committed transfers exactly"
                        : "Ledger mismatch (missing or duplicate Kafka events): diff=" + (actualEntries - expectedEntries)
        ));

        // 5. Header propagation: X-Correlation-Id round-trips intact on every completed HTTP response
        boolean headersOk = evidence.correlationMismatches() == 0 && evidence.correlationMatches() > 0;
        results.add(new InvariantResult(
                "HEADER_PROPAGATION",
                headersOk,
                "0 mismatches (all responses echo X-Correlation-Id)",
                "matches=" + evidence.correlationMatches() + ", mismatches=" + evidence.correlationMismatches(),
                headersOk
                        ? "X-Correlation-Id echoed intact on all responses; W3C traceparent sent on " + evidence.traceparentSent() + " requests"
                        : "Missing or mismatched X-Correlation-Id response headers observed"
        ));

        return results;
    }

    private static BigDecimal sumBalances(Map<String, BigDecimal> balances) {
        BigDecimal sum = BigDecimal.ZERO.setScale(LoadTestConfig.MONEY_SCALE, LoadTestConfig.ROUNDING);
        for (BigDecimal v : balances.values()) {
            sum = sum.add(LoadTestConfig.money(v));
        }
        return sum;
    }

    public record Evidence(
            Map<String, BigDecimal> balancesBefore,
            Map<String, BigDecimal> balancesAfter,
            Map<String, BigDecimal> expectedNetDeltaByAccount,
            long uniqueCommittedTransfers,
            long duplicateReplaysSent,
            long ledgerEntriesBefore,
            long ledgerEntriesAfter,
            long correlationMatches,
            long correlationMismatches,
            long traceparentSent
    ) {
    }

    public record InvariantResult(
            String name,
            boolean passed,
            String expected,
            String actual,
            String detail
    ) {
    }
}
