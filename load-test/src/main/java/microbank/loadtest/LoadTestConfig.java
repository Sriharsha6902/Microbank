package microbank.loadtest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.util.Map;

/**
 * Immutable configuration for a load-test run.
 */
public record LoadTestConfig(
        String profile,
        String baseUrl,
        TransferMode transferMode,
        int targetRps,
        int rampUpSeconds,
        int durationSeconds,
        int accountCount,
        int hotAccounts,
        BigDecimal initialBalance,
        BigDecimal minTransferAmount,
        BigDecimal maxTransferAmount,
        double readRatio,
        double duplicateReplayRatio,
        double hotAccountBias,
        int settleTimeoutSeconds,
        int requestTimeoutMillis,
        String username,
        String password,
        String authToken,
        String traceSampleFlag,
        Path outputDir
) {
    public static final int MONEY_SCALE = 4;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;

    public enum TransferMode {
        TRANSACTION,
        SAGA
    }

    public static LoadTestConfig forProfile(String profile) {
        String normalized = profile == null ? "smoke" : profile.trim().toLowerCase();
        return switch (normalized) {
            case "target", "1000rps" -> new LoadTestConfig(
                    "target",
                    envOr("LOAD_TEST_BASE_URL", "http://localhost:8080"),
                    parseMode(envOr("LOAD_TEST_TRANSFER_MODE", "transaction")),
                    1000,
                    15,
                    60,
                    50,
                    5,
                    money("1000000.0000"),
                    money("1.0000"),
                    money("25.0000"),
                    0.40,
                    0.10,
                    0.50,
                    60,
                    5000,
                    envOr("LOAD_TEST_USERNAME", ""),
                    envOr("LOAD_TEST_PASSWORD", "LoadTest#2026!"),
                    envOr("LOAD_TEST_AUTH_TOKEN", ""),
                    envOr("LOAD_TEST_TRACE_FLAG", "00"),
                    Path.of("build", "reports")
            );
            case "smoke" -> new LoadTestConfig(
                    "smoke",
                    envOr("LOAD_TEST_BASE_URL", "http://localhost:8080"),
                    parseMode(envOr("LOAD_TEST_TRANSFER_MODE", "transaction")),
                    50,
                    3,
                    15,
                    10,
                    2,
                    money("100000.0000"),
                    money("1.0000"),
                    money("25.0000"),
                    0.40,
                    0.10,
                    0.50,
                    30,
                    5000,
                    envOr("LOAD_TEST_USERNAME", ""),
                    envOr("LOAD_TEST_PASSWORD", "LoadTest#2026!"),
                    envOr("LOAD_TEST_AUTH_TOKEN", ""),
                    envOr("LOAD_TEST_TRACE_FLAG", "01"),
                    Path.of("build", "reports")
            );
            default -> throw new IllegalArgumentException("Unknown profile: " + profile + " (expected 'smoke' or 'target')");
        };
    }

    public static LoadTestConfig fromArgs(String[] args) {
        Map<String, String> flags = parseFlags(args);
        LoadTestConfig base = forProfile(flags.getOrDefault("profile", "smoke"));
        return new LoadTestConfig(
                flags.getOrDefault("profile", base.profile()),
                stripTrailingSlash(flags.getOrDefault("base-url", base.baseUrl())),
                flags.containsKey("transfer-mode") ? parseMode(flags.get("transfer-mode")) : base.transferMode(),
                intFlag(flags, "rps", base.targetRps()),
                intFlag(flags, "ramp-up", base.rampUpSeconds()),
                intFlag(flags, "duration", base.durationSeconds()),
                Math.max(2, intFlag(flags, "accounts", base.accountCount())),
                Math.max(1, intFlag(flags, "hot-accounts", base.hotAccounts())),
                flags.containsKey("initial-balance") ? money(flags.get("initial-balance")) : base.initialBalance(),
                base.minTransferAmount(),
                base.maxTransferAmount(),
                doubleFlag(flags, "read-ratio", base.readRatio()),
                doubleFlag(flags, "duplicate-ratio", base.duplicateReplayRatio()),
                doubleFlag(flags, "hot-bias", base.hotAccountBias()),
                intFlag(flags, "settle-seconds", base.settleTimeoutSeconds()),
                intFlag(flags, "timeout-ms", base.requestTimeoutMillis()),
                flags.getOrDefault("username", base.username()),
                flags.getOrDefault("password", base.password()),
                flags.getOrDefault("auth-token", base.authToken()),
                flags.getOrDefault("trace-flag", base.traceSampleFlag()),
                flags.containsKey("output-dir") ? Path.of(flags.get("output-dir")) : base.outputDir()
        );
    }

    public static BigDecimal money(String raw) {
        return new BigDecimal(raw).setScale(MONEY_SCALE, ROUNDING);
    }

    public static BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, ROUNDING);
    }

    private static Map<String, String> parseFlags(String[] args) {
        java.util.LinkedHashMap<String, String> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (!a.startsWith("--")) continue;
            String trimmed = a.substring(2);
            int eq = trimmed.indexOf('=');
            if (eq > 0) {
                map.put(trimmed.substring(0, eq), trimmed.substring(eq + 1));
            } else if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                map.put(trimmed, args[++i]);
            }
        }
        return map;
    }

    private static int intFlag(Map<String, String> flags, String key, int def) {
        return flags.containsKey(key) ? Integer.parseInt(flags.get(key)) : def;
    }

    private static double doubleFlag(Map<String, String> flags, String key, double def) {
        return flags.containsKey(key) ? Double.parseDouble(flags.get(key)) : def;
    }

    private static TransferMode parseMode(String raw) {
        return "saga".equalsIgnoreCase(raw.trim()) ? TransferMode.SAGA : TransferMode.TRANSACTION;
    }

    private static String envOr(String name, String def) {
        String val = System.getenv(name);
        return (val == null || val.isBlank()) ? def : val.trim();
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
