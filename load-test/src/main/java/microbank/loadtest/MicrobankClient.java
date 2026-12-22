package microbank.loadtest;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

/**
 * JDK 21 HttpClient wrapper targeting MicroBank's real Gateway/service endpoints.
 * Propagates X-Correlation-Id and W3C traceparent on every request.
 */
public class MicrobankClient {
    public static final String CORRELATION_HEADER = "X-Correlation-Id";
    public static final String TRACEPARENT_HEADER = "traceparent";
    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final LoadTestConfig config;
    private final HttpClient httpClient;

    public MicrobankClient(LoadTestConfig config) {
        this.config = config;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(Math.min(config.requestTimeoutMillis(), 3000)))
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .build();
    }

    public AuthSession authenticate(String runId) {
        if (config.authToken() != null && !config.authToken().isBlank()) {
            String user = config.username().isBlank() ? "loadtest-user" : config.username();
            return new AuthSession(user, config.authToken());
        }
        String username = config.username().isBlank() ? "ltuser_" + runId : config.username();
        return authenticateUser(username, config.password(), "lt-auth-" + runId);
    }

    public AuthSession authenticateUser(String username, String password, String correlationId) {
        String email = username + "@microbank.local";

        Map<String, Object> registerBody = new LinkedHashMap<>();
        registerBody.put("username", username);
        registerBody.put("email", email);
        registerBody.put("password", password);

        CallResult reg = send("POST", "/auth/register", MiniJson.stringify(registerBody), null, null, correlationId);
        if (reg.status() >= 200 && reg.status() < 300) {
            Map<String, Object> parsed = MiniJson.parseObject(reg.body());
            return new AuthSession(username, MiniJson.getString(parsed, "accessToken"));
        }

        // Fall back to login if username already exists
        Map<String, Object> loginBody = new LinkedHashMap<>();
        loginBody.put("username", username);
        loginBody.put("password", password);
        CallResult login = send("POST", "/auth/login", MiniJson.stringify(loginBody), null, null, correlationId + "-login");
        if (login.status() >= 200 && login.status() < 300) {
            Map<String, Object> parsed = MiniJson.parseObject(login.body());
            return new AuthSession(username, MiniJson.getString(parsed, "accessToken"));
        }
        throw new IllegalStateException("Authentication failed for " + username + ": register=" + reg.status() + " " + reg.body()
                + ", login=" + login.status() + " " + login.body());
    }

    public String createAccount(String token, String username, int index, BigDecimal initialBalance, String runId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("firstName", "Load");
        body.put("lastName", "User" + index);
        body.put("contactNo", String.format("90000%05d", index % 100000));
        body.put("email", username + "@microbank.local");
        body.put("initialBalance", LoadTestConfig.money(initialBalance));

        CallResult res = send("POST", "/account/create", MiniJson.stringify(body), token, null,
                "lt-seed-" + runId + "-" + index);
        if (res.status() < 200 || res.status() >= 300) {
            throw new IllegalStateException("Failed to create account #" + index + ": HTTP " + res.status() + " " + res.body());
        }
        Map<String, Object> parsed = MiniJson.parseObject(res.body());
        String accountId = MiniJson.getString(parsed, "accountId");
        if (accountId == null || accountId.isBlank()) {
            throw new IllegalStateException("Account creation response missing accountId: " + res.body());
        }
        return accountId;
    }

    public CallResult getAccount(String token, String accountId, String correlationId) {
        return send("GET", "/account/" + accountId, null, token, null, correlationId);
    }

    public BigDecimal fetchBalance(String token, String accountId, String correlationId) {
        CallResult res = getAccount(token, accountId, correlationId);
        if (res.status() < 200 || res.status() >= 300) {
            throw new IllegalStateException("Failed to read balance for " + accountId + ": HTTP " + res.status() + " " + res.body());
        }
        Map<String, Object> parsed = MiniJson.parseObject(res.body());
        BigDecimal bal = MiniJson.getDecimal(parsed, "balance");
        if (bal == null) {
            throw new IllegalStateException("Account response missing balance: " + res.body());
        }
        return LoadTestConfig.money(bal);
    }

    public long fetchLedgerEntryCount(String token, String accountId, String correlationId) {
        CallResult res = send("GET", "/ledger/account/" + accountId + "?page=0&size=1", null, token, null, correlationId);
        if (res.status() < 200 || res.status() >= 300) {
            throw new IllegalStateException("Failed to query ledger count for " + accountId + ": HTTP " + res.status() + " " + res.body());
        }
        Map<String, Object> parsed = MiniJson.parseObject(res.body());
        return MiniJson.getLong(parsed, "totalElements", 0L);
    }

    public CallResult transfer(String token, TransferRequest tx, String correlationId) {
        String path;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fromAccountId", tx.fromAccountId());
        body.put("toAccountId", tx.toAccountId());
        body.put("amount", LoadTestConfig.money(tx.amount()));
        body.put("description", "load-test " + tx.idempotencyKey());
        body.put("idempotencyKey", tx.idempotencyKey());

        if (config.transferMode() == LoadTestConfig.TransferMode.SAGA) {
            path = "/saga/transfer";
        } else {
            path = "/transaction/transfer";
            body.put("transactionType", "TRANSFER");
        }
        return send("POST", path, MiniJson.stringify(body), token, tx.idempotencyKey(), correlationId);
    }

    private CallResult send(String method, String path, String jsonBody, String token,
                            String idempotencyKey, String correlationId) {
        String traceparent = randomTraceparent(config.traceSampleFlag());
        HttpRequest.Builder req = HttpRequest.newBuilder()
                .uri(URI.create(config.baseUrl() + path))
                .timeout(Duration.ofMillis(config.requestTimeoutMillis()))
                .header(CORRELATION_HEADER, correlationId)
                .header(TRACEPARENT_HEADER, traceparent)
                .header("Accept", "application/json");
        if (token != null && !token.isBlank()) {
            req.header("Authorization", "Bearer " + token);
        }
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            req.header(IDEMPOTENCY_HEADER, idempotencyKey);
        }
        if ("GET".equals(method)) {
            req.GET();
        } else {
            req.header("Content-Type", "application/json");
            req.method(method, HttpRequest.BodyPublishers.ofString(jsonBody == null ? "" : jsonBody));
        }

        long start = System.nanoTime();
        try {
            HttpResponse<String> response = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString());
            long elapsed = System.nanoTime() - start;
            String echoed = response.headers().firstValue(CORRELATION_HEADER).orElse(null);
            boolean corrMatched = correlationId.equals(echoed);
            return new CallResult(response.statusCode(), response.body(), elapsed, corrMatched, null);
        } catch (Exception ex) {
            long elapsed = System.nanoTime() - start;
            return new CallResult(0, "", elapsed, false, ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
    }

    static String randomTraceparent(String sampleFlag) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        String flag = ("01".equals(sampleFlag) || "00".equals(sampleFlag)) ? sampleFlag : "00";
        long traceHi = nonZero(rng);
        long traceLo = nonZero(rng);
        long spanId = nonZero(rng);
        return String.format("00-%016x%016x-%016x-%s", traceHi, traceLo, spanId, flag);
    }

    private static long nonZero(ThreadLocalRandom rng) {
        long v = rng.nextLong();
        return v == 0L ? 1L : v;
    }

    public record AuthSession(String username, String accessToken) {
    }

    public record TransferRequest(String fromAccountId, String toAccountId, BigDecimal amount, String idempotencyKey) {
    }

    public record CallResult(int status, String body, long latencyNanos, boolean correlationMatched, String error) {
    }
}
