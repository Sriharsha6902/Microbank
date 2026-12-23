package microbank.loadtest;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;

/**
 * Coordinates auth/seeding, open-model mixed workload execution, Kafka settling,
 * BigDecimal invariant verification, and report generation.
 */
public class LoadTestRunner {

    private final LoadTestConfig config;
    private final MicrobankClient client;

    public LoadTestRunner(LoadTestConfig config) {
        this.config = config;
        this.client = new MicrobankClient(config);
    }

    public ReportWriter.LoadTestReport run() throws IOException {
        String runId = Long.toString(Instant.now().toEpochMilli(), 36);
        boolean sharedTokenMode = config.authToken() != null && !config.authToken().isBlank();
        String baseUser = config.username().isBlank() ? "ltuser_" + runId : config.username();

        // 1. Seed one unique user + account per slot (account_service enforces 1 account per username/email)
        List<String> accounts = new ArrayList<>(config.accountCount());
        Map<String, String> accountTokens = new HashMap<>(config.accountCount());
        Map<String, BigDecimal> balancesBefore = new LinkedHashMap<>();
        long ledgerEntriesBefore = 0L;
        for (int i = 0; i < config.accountCount(); i++) {
            String accountUser = baseUser + "_" + i;
            String accountToken;
            if (sharedTokenMode) {
                accountToken = config.authToken();
            } else {
                accountToken = client.authenticateUser(accountUser, config.password(), "lt-auth-" + runId + "-" + i)
                        .accessToken();
            }
            String accId = client.createAccount(accountToken, accountUser, i, config.initialBalance(), runId);
            accounts.add(accId);
            accountTokens.put(accId, accountToken);
            balancesBefore.put(accId, client.fetchBalance(accountToken, accId, "lt-bal0-" + runId + "-" + i));
            ledgerEntriesBefore += client.fetchLedgerEntryCount(accountToken, accId, "lt-led0-" + runId + "-" + i);
        }

        // 2. Shared concurrent metrics & idempotency ledger
        LatencyRecorder latency = new LatencyRecorder();
        Map<String, LongAdder> statusCounts = new ConcurrentHashMap<>();
        LongAdder totalRequests = new LongAdder();
        LongAdder successCount = new LongAdder();
        LongAdder errorCount = new LongAdder();
        LongAdder correlationMatches = new LongAdder();
        LongAdder correlationMismatches = new LongAdder();
        LongAdder traceparentSent = new LongAdder();
        LongAdder duplicateReplaysSent = new LongAdder();

        Map<String, MicrobankClient.TransferRequest> committedByKey = new ConcurrentHashMap<>();
        CopyOnWriteArrayList<MicrobankClient.TransferRequest> replayPool = new CopyOnWriteArrayList<>();

        int hotCount = Math.min(config.hotAccounts(), accounts.size());

        // 3. Execute open-model paced mixed workload
        RatePacer.PacingResult pacing = RatePacer.execute(
                config.targetRps(),
                config.rampUpSeconds(),
                config.durationSeconds(),
                seq -> {
                    ThreadLocalRandom rng = ThreadLocalRandom.current();
                    String corrId = "lt-" + runId + "-" + seq;
                    traceparentSent.increment();
                    totalRequests.increment();

                    MicrobankClient.CallResult res;
                    if (rng.nextDouble() < config.readRatio()) {
                        String accountId = pickAccount(accounts, hotCount, config.hotAccountBias(), rng);
                        res = client.getAccount(accountTokens.get(accountId), accountId, corrId);
                    } else {
                        boolean doReplay = !replayPool.isEmpty() && rng.nextDouble() < config.duplicateReplayRatio();
                        MicrobankClient.TransferRequest tx;
                        if (doReplay) {
                            int idx = rng.nextInt(replayPool.size());
                            tx = replayPool.get(idx);
                            duplicateReplaysSent.increment();
                        } else {
                            String from = pickAccount(accounts, hotCount, config.hotAccountBias(), rng);
                            String to = pickDifferentAccount(accounts, from, hotCount, config.hotAccountBias(), rng);
                            BigDecimal amount = randomAmount(config.minTransferAmount(), config.maxTransferAmount(), rng);
                            String key = "lt-" + runId + "-tx-" + seq;
                            tx = new MicrobankClient.TransferRequest(from, to, amount, key);
                        }
                        res = client.transfer(accountTokens.get(tx.fromAccountId()), tx, corrId);
                        if (isTransferCommitted(res)) {
                            committedByKey.putIfAbsent(tx.idempotencyKey(), tx);
                            if (!doReplay && replayPool.size() < 5000) {
                                replayPool.add(tx);
                            }
                        }
                    }

                    latency.recordNanos(res.latencyNanos());
                    String statusKey = res.status() == 0 ? "ERR_IO" : String.valueOf(res.status());
                    statusCounts.computeIfAbsent(statusKey, k -> new LongAdder()).increment();
                    if (res.status() >= 200 && res.status() < 300) {
                        successCount.increment();
                    } else {
                        errorCount.increment();
                    }
                    if (res.correlationMatched()) {
                        correlationMatches.increment();
                    } else if (res.status() > 0) {
                        correlationMismatches.increment();
                    }
                }
        );

        // 4. Compute exact BigDecimal per-account expected net deltas from unique committed transfers
        Map<String, BigDecimal> expectedDelta = new LinkedHashMap<>();
        for (String acc : accounts) {
            expectedDelta.put(acc, LoadTestConfig.money("0.0000"));
        }
        for (MicrobankClient.TransferRequest tx : committedByKey.values()) {
            BigDecimal amt = LoadTestConfig.money(tx.amount());
            expectedDelta.compute(tx.fromAccountId(), (k, v) -> v.subtract(amt));
            expectedDelta.compute(tx.toAccountId(), (k, v) -> v.add(amt));
        }

        // 5. Wait/poll settling window for async Kafka consumers (ledger-service, etc.)
        long expectedLedgerAfter = ledgerEntriesBefore + (committedByKey.size() * 2L);
        long ledgerEntriesAfter = waitForLedgerSettling(accountTokens, accounts, expectedLedgerAfter, runId);

        // 6. Read final balances and run exact BigDecimal invariants
        Map<String, BigDecimal> balancesAfter = new LinkedHashMap<>();
        for (int i = 0; i < accounts.size(); i++) {
            String accId = accounts.get(i);
            balancesAfter.put(accId, client.fetchBalance(accountTokens.get(accId), accId, "lt-bal1-" + runId + "-" + i));
        }

        InvariantChecker.Evidence evidence = new InvariantChecker.Evidence(
                balancesBefore,
                balancesAfter,
                expectedDelta,
                committedByKey.size(),
                duplicateReplaysSent.sum(),
                ledgerEntriesBefore,
                ledgerEntriesAfter,
                correlationMatches.sum(),
                correlationMismatches.sum(),
                traceparentSent.sum()
        );
        List<InvariantChecker.InvariantResult> invariants = InvariantChecker.check(evidence);
        boolean allPassed = invariants.stream().allMatch(InvariantChecker.InvariantResult::passed);

        Map<String, Long> finalStatuses = new TreeMap<>();
        statusCounts.forEach((k, v) -> finalStatuses.put(k, v.sum()));

        List<String> notes = buildNotes(config, pacing.overallAchievedRps(), finalStatuses);

        ReportWriter.LoadTestReport report = new ReportWriter.LoadTestReport(
                ReportWriter.LoadTestReport.nowIso(),
                config.profile(),
                config.baseUrl(),
                config.transferMode().name().toLowerCase(),
                config.targetRps(),
                pacing.overallAchievedRps(),
                pacing.elapsedSeconds(),
                totalRequests.sum(),
                successCount.sum(),
                errorCount.sum(),
                finalStatuses,
                latency.snapshot(),
                committedByKey.size(),
                duplicateReplaysSent.sum(),
                ledgerEntriesBefore,
                ledgerEntriesAfter,
                correlationMatches.sum(),
                correlationMismatches.sum(),
                traceparentSent.sum(),
                allPassed,
                invariants,
                notes
        );

        ReportWriter.write(config.outputDir(), report);
        return report;
    }

    private long waitForLedgerSettling(Map<String, String> accountTokens, List<String> accounts, long targetEntries, String runId) {
        long deadline = System.currentTimeMillis() + (config.settleTimeoutSeconds() * 1000L);
        long lastCount = 0L;
        int attempt = 0;
        while (true) {
            long sum = 0L;
            for (int i = 0; i < accounts.size(); i++) {
                String accId = accounts.get(i);
                sum += client.fetchLedgerEntryCount(accountTokens.get(accId), accId,
                        "lt-settle-" + runId + "-" + attempt + "-" + i);
            }
            lastCount = sum;
            if (sum >= targetEntries || System.currentTimeMillis() >= deadline) {
                return lastCount;
            }
            attempt++;
            try {
                Thread.sleep(500L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return lastCount;
            }
        }
    }

    static boolean isTransferCommitted(MicrobankClient.CallResult res) {
        if (res.status() < 200 || res.status() >= 300) return false;
        if (res.body() == null || res.body().isBlank()) return true;
        try {
            Map<String, Object> parsed = MiniJson.parseObject(res.body());
            String status = MiniJson.getString(parsed, "status");
            if (status == null) return true;
            return !"FAILED".equalsIgnoreCase(status)
                    && !"COMPENSATED".equalsIgnoreCase(status)
                    && !"REVERSED".equalsIgnoreCase(status)
                    && !"PENDING".equalsIgnoreCase(status);
        } catch (Exception ignored) {
            return true;
        }
    }

    private static String pickAccount(List<String> accounts, int hotCount, double hotBias, ThreadLocalRandom rng) {
        if (hotCount > 0 && rng.nextDouble() < hotBias) {
            return accounts.get(rng.nextInt(hotCount));
        }
        return accounts.get(rng.nextInt(accounts.size()));
    }

    private static String pickDifferentAccount(List<String> accounts, String from, int hotCount,
                                               double hotBias, ThreadLocalRandom rng) {
        for (int i = 0; i < 10; i++) {
            String candidate = pickAccount(accounts, hotCount, hotBias, rng);
            if (!candidate.equals(from)) return candidate;
        }
        int nextIdx = (accounts.indexOf(from) + 1) % accounts.size();
        return accounts.get(nextIdx);
    }

    private static BigDecimal randomAmount(BigDecimal min, BigDecimal max, ThreadLocalRandom rng) {
        BigDecimal span = max.subtract(min);
        BigDecimal factor = BigDecimal.valueOf(rng.nextDouble());
        return min.add(span.multiply(factor)).setScale(LoadTestConfig.MONEY_SCALE, RoundingMode.HALF_EVEN);
    }

    private static List<String> buildNotes(LoadTestConfig cfg, double achievedRps, Map<String, Long> statuses) {
        List<String> notes = new ArrayList<>();
        if (achievedRps < cfg.targetRps() * 0.95) {
            notes.add(String.format(Locale.ROOT,
                    "Measured throughput (%.2f RPS) was below target (%d RPS). On a 16 GB Windows 11 host running all 10 services, inspect HikariCP maximum-pool-size, Kafka partition count, JVM -Xmx/GC pauses, Gateway Reactor threads, and lower TRACING_SAMPLING_PROBABILITY (e.g. 0.05) + WSL2 memory cap.",
                    achievedRps, cfg.targetRps()));
        }
        if (statuses.containsKey("409") || statuses.containsKey("422")) {
            notes.add("Optimistic-lock/conflict or insufficient-funds responses (409/422) occurred under hot-account contention; only unique committed 2xx transfers are counted in consistency invariants.");
        }
        if (statuses.containsKey("ERR_IO")) {
            notes.add("Client-side I/O or timeout errors occurred (ERR_IO); verify server readiness, timeout-ms, and available RAM/CPU.");
        }
        return notes;
    }
}
