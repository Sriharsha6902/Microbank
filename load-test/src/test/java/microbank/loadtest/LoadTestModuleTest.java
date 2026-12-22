package microbank.loadtest;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class LoadTestModuleTest {

    @Test
    void endToEndLoadTestPassesAgainstLocalMockMicrobank(@TempDir Path reportDir) throws Exception {
        MockMicrobankServer mock = new MockMicrobankServer();
        mock.start();
        try {
            LoadTestConfig config = new LoadTestConfig(
                    "unit-smoke",
                    "http://127.0.0.1:" + mock.port(),
                    LoadTestConfig.TransferMode.TRANSACTION,
                    40,
                    1,
                    2,
                    6,
                    2,
                    LoadTestConfig.money("10000.0000"),
                    LoadTestConfig.money("1.0000"),
                    LoadTestConfig.money("15.0000"),
                    0.35,
                    0.25,
                    0.50,
                    5,
                    3000,
                    "ltunit",
                    "Pass#1234!",
                    "",
                    "01",
                    reportDir
            );

            ReportWriter.LoadTestReport report = new LoadTestRunner(config).run();

            assertTrue(report.totalRequests() >= 60, "Expected open-model pacer to dispatch >= 60 requests, got " + report.totalRequests());
            assertTrue(report.duplicateReplaysSent() > 0, "Expected duplicate Idempotency-Key replays to be generated");
            assertTrue(report.uniqueCommittedTransfers() > 0, "Expected unique committed transfers > 0");
            assertEquals(0L, report.errorCount(), "Unexpected HTTP errors: " + report.statusCounts());
            assertEquals(0L, report.correlationMismatches(), "Expected zero X-Correlation-Id mismatches");
            assertTrue(report.traceparentSent() == report.totalRequests(), "Expected traceparent on every request");
            assertTrue(report.allInvariantsPassed(), "All invariants must pass: " + report.invariants());

            Path jsonReport = reportDir.resolve("load-test-report.json");
            Path mdReport = reportDir.resolve("load-test-report.md");
            assertTrue(Files.exists(jsonReport));
            assertTrue(Files.exists(mdReport));
            Map<String, Object> parsed = MiniJson.parseObject(Files.readString(jsonReport));
            assertEquals(true, parsed.get("allInvariantsPassed"));
            assertNotNull(parsed.get("latencyMs"));
            assertTrue(Files.readString(mdReport).contains("MONEY_CONSERVATION"));
        } finally {
            mock.stop();
        }
    }

    @Test
    void ratePacerSustainsConfiguredArrivalRate() {
        AtomicLong count = new AtomicLong();
        RatePacer.PacingResult res = RatePacer.execute(50, 0, 1, seq -> count.incrementAndGet());
        assertTrue(res.totalDispatched() >= 48 && res.totalDispatched() <= 52,
                "Expected ~50 dispatched in 1s at 50 RPS, got " + res.totalDispatched());
        assertEquals(res.totalDispatched(), count.get());
        assertTrue(res.overallAchievedRps() >= 35.0, "Expected achieved RPS near 50, got " + res.overallAchievedRps());
    }

    @Test
    void invariantCheckerDetectsEveryInjectedViolation() {
        Map<String, BigDecimal> before = Map.of(
                "A1", LoadTestConfig.money("100.0000"),
                "A2", LoadTestConfig.money("100.0000")
        );
        Map<String, BigDecimal> afterLeakAndNegative = Map.of(
                "A1", LoadTestConfig.money("-5.0000"),
                "A2", LoadTestConfig.money("125.0000")
        );
        Map<String, BigDecimal> expectedDelta = Map.of(
                "A1", LoadTestConfig.money("-25.0000"),
                "A2", LoadTestConfig.money("25.0000")
        );

        InvariantChecker.Evidence bad = new InvariantChecker.Evidence(
                before,
                afterLeakAndNegative,
                expectedDelta,
                1L,
                2L,
                0L,
                1L, // missing 1 ledger entry
                10L,
                1L, // 1 mismatched correlation header
                11L
        );

        List<InvariantChecker.InvariantResult> results = InvariantChecker.check(bad);
        assertEquals(5, results.size());
        for (InvariantChecker.InvariantResult r : results) {
            assertFalse(r.passed(), "Expected invariant to fail: " + r.name());
        }
    }

    /**
     * Lightweight in-memory mock implementing MicroBank's auth, account, transfer (with idempotency),
     * and ledger endpoints so unit tests need zero Docker containers.
     */
    private static final class MockMicrobankServer {
        private final HttpServer server;
        private final AtomicInteger accSeq = new AtomicInteger(1);
        private final Map<String, BigDecimal> balances = new ConcurrentHashMap<>();
        private final Map<String, String> ownersByAccount = new ConcurrentHashMap<>();
        private final Set<String> usedUsernames = ConcurrentHashMap.newKeySet();
        private final Set<String> usedEmails = ConcurrentHashMap.newKeySet();
        private final Map<String, Long> ledgerCounts = new ConcurrentHashMap<>();
        private final Set<String> processedKeys = ConcurrentHashMap.newKeySet();
        private final Object txLock = new Object();

        MockMicrobankServer() throws IOException {
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            this.server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            this.server.createContext("/auth/register", this::handleAuth);
            this.server.createContext("/auth/login", this::handleAuth);
            this.server.createContext("/account/create", this::handleCreateAccount);
            this.server.createContext("/account/", this::handleGetAccount);
            this.server.createContext("/transaction/transfer", this::handleTransfer);
            this.server.createContext("/ledger/account/", this::handleLedgerCount);
        }

        void start() {
            server.start();
        }

        void stop() {
            server.stop(0);
        }

        int port() {
            return server.getAddress().getPort();
        }

        private void handleAuth(HttpExchange ex) throws IOException {
            echoCorrelation(ex);
            Map<String, Object> req = MiniJson.parseObject(readBody(ex));
            String username = MiniJson.getString(req, "username");
            writeJson(ex, 201, Map.of("accessToken", "mock-jwt-" + username, "username", username));
        }

        private void handleCreateAccount(HttpExchange ex) throws IOException {
            echoCorrelation(ex);
            Map<String, Object> req = MiniJson.parseObject(readBody(ex));
            String username = MiniJson.getString(req, "username");
            String email = MiniJson.getString(req, "email");
            // Mirror real account_service UNIQUE(username) and UNIQUE(email) constraints
            if (!usedUsernames.add(username)) {
                writeJson(ex, 409, Map.of("message", "Account already exists with this username", "success", false));
                return;
            }
            if (!usedEmails.add(email)) {
                writeJson(ex, 409, Map.of("message", "Account already exists with this email address", "success", false));
                return;
            }
            String id = "ACC" + accSeq.getAndIncrement();
            BigDecimal initial = LoadTestConfig.money(MiniJson.getDecimal(req, "initialBalance"));
            balances.put(id, initial);
            ownersByAccount.put(id, "mock-jwt-" + username);
            ledgerCounts.put(id, 0L);
            writeJson(ex, 201, Map.of("accountId", id, "username", username, "balance", initial, "success", true));
        }

        private void handleGetAccount(HttpExchange ex) throws IOException {
            echoCorrelation(ex);
            String path = ex.getRequestURI().getPath();
            String id = path.substring("/account/".length());
            BigDecimal bal = balances.get(id);
            if (bal == null) {
                writeJson(ex, 404, Map.of("error", "Not found"));
                return;
            }
            String auth = ex.getRequestHeaders().getFirst("Authorization");
            String expectedBearer = "Bearer " + ownersByAccount.get(id);
            if (!expectedBearer.equals(auth)) {
                writeJson(ex, 403, Map.of("error", "Forbidden"));
                return;
            }
            writeJson(ex, 200, Map.of("accountId", id, "balance", bal, "success", true));
        }

        private void handleTransfer(HttpExchange ex) throws IOException {
            echoCorrelation(ex);
            assertNotNull(ex.getRequestHeaders().getFirst(MicrobankClient.TRACEPARENT_HEADER));
            Map<String, Object> req = MiniJson.parseObject(readBody(ex));
            String key = ex.getRequestHeaders().getFirst(MicrobankClient.IDEMPOTENCY_HEADER);
            if (key == null || key.isBlank()) {
                key = MiniJson.getString(req, "idempotencyKey");
            }
            String from = MiniJson.getString(req, "fromAccountId");
            String to = MiniJson.getString(req, "toAccountId");
            BigDecimal amount = LoadTestConfig.money(MiniJson.getDecimal(req, "amount"));

            synchronized (txLock) {
                if (processedKeys.add(key)) {
                    BigDecimal fromBal = balances.get(from);
                    if (fromBal.compareTo(amount) < 0) {
                        processedKeys.remove(key);
                        writeJson(ex, 422, Map.of("status", "FAILED", "failureReason", "Insufficient balance"));
                        return;
                    }
                    balances.put(from, fromBal.subtract(amount));
                    balances.put(to, balances.get(to).add(amount));
                    ledgerCounts.compute(from, (k, v) -> v + 1);
                    ledgerCounts.compute(to, (k, v) -> v + 1);
                }
            }
            writeJson(ex, 200, Map.of("status", "COMPLETED", "transactionReference", key, "amount", amount));
        }

        private void handleLedgerCount(HttpExchange ex) throws IOException {
            echoCorrelation(ex);
            String path = ex.getRequestURI().getPath();
            String id = path.substring("/ledger/account/".length());
            long count = ledgerCounts.getOrDefault(id, 0L);
            writeJson(ex, 200, Map.of("content", List.of(), "totalElements", count));
        }

        private static void echoCorrelation(HttpExchange ex) {
            String corr = ex.getRequestHeaders().getFirst(MicrobankClient.CORRELATION_HEADER);
            if (corr != null) {
                ex.getResponseHeaders().set(MicrobankClient.CORRELATION_HEADER, corr);
            }
        }

        private static String readBody(HttpExchange ex) throws IOException {
            return new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        }

        private static void writeJson(HttpExchange ex, int status, Map<String, Object> body) throws IOException {
            byte[] bytes = MiniJson.stringify(body).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        }
    }
}
