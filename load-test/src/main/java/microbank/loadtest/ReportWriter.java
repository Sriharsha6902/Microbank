package microbank.loadtest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/**
 * Emits console summary, JSON report, and Markdown report for each load-test run.
 */
public final class ReportWriter {

    private ReportWriter() {
    }

    public static void write(Path outputDir, LoadTestReport report) throws IOException {
        Files.createDirectories(outputDir);
        Path jsonPath = outputDir.resolve("load-test-report.json");
        Path mdPath = outputDir.resolve("load-test-report.md");

        Files.writeString(jsonPath, toJson(report), StandardCharsets.UTF_8);
        Files.writeString(mdPath, toMarkdown(report), StandardCharsets.UTF_8);
        printConsole(report, jsonPath, mdPath);
    }

    public static String toJson(LoadTestReport r) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("timestamp", r.timestamp());
        root.put("profile", r.profile());
        root.put("baseUrl", r.baseUrl());
        root.put("transferMode", r.transferMode());
        root.put("targetRps", r.targetRps());
        root.put("actualAchievedRps", round2(r.actualAchievedRps()));
        root.put("elapsedSeconds", round2(r.elapsedSeconds()));
        root.put("totalRequests", r.totalRequests());
        root.put("successCount", r.successCount());
        root.put("errorCount", r.errorCount());
        root.put("statusCounts", r.statusCounts());

        Map<String, Object> lat = new LinkedHashMap<>();
        lat.put("minMs", r.latency().minMs());
        lat.put("p50Ms", r.latency().p50Ms());
        lat.put("p95Ms", r.latency().p95Ms());
        lat.put("p99Ms", r.latency().p99Ms());
        lat.put("p999Ms", r.latency().p999Ms());
        lat.put("maxMs", r.latency().maxMs());
        lat.put("meanMs", r.latency().meanMs());
        root.put("latencyMs", lat);

        root.put("uniqueCommittedTransfers", r.uniqueCommittedTransfers());
        root.put("duplicateReplaysSent", r.duplicateReplaysSent());
        root.put("ledgerEntriesBefore", r.ledgerEntriesBefore());
        root.put("ledgerEntriesAfter", r.ledgerEntriesAfter());
        root.put("correlationMatches", r.correlationMatches());
        root.put("correlationMismatches", r.correlationMismatches());
        root.put("traceparentSent", r.traceparentSent());
        root.put("allInvariantsPassed", r.allInvariantsPassed());

        List<Map<String, Object>> invList = new ArrayList<>();
        for (InvariantChecker.InvariantResult inv : r.invariants()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", inv.name());
            m.put("passed", inv.passed());
            m.put("expected", inv.expected());
            m.put("actual", inv.actual());
            m.put("detail", inv.detail());
            invList.add(m);
        }
        root.put("invariants", invList);
        root.put("notes", r.notes());
        return MiniJson.pretty(root) + System.lineSeparator();
    }

    public static String toMarkdown(LoadTestReport r) {
        StringBuilder sb = new StringBuilder();
        sb.append("# MicroBank Load & Consistency Test Report\n\n");
        sb.append("- **Timestamp:** ").append(r.timestamp()).append("\n");
        sb.append("- **Profile:** `").append(r.profile()).append("`\n");
        sb.append("- **Base URL:** `").append(r.baseUrl()).append("`\n");
        sb.append("- **Transfer Mode:** `").append(r.transferMode()).append("`\n");
        sb.append("- **Target RPS:** ").append(r.targetRps()).append("\n");
        sb.append("- **Actual Achieved RPS:** ").append(round2(r.actualAchievedRps())).append("\n");
        sb.append("- **Elapsed Seconds:** ").append(round2(r.elapsedSeconds())).append("\n");
        sb.append("- **Total Requests:** ").append(r.totalRequests()).append(" (success=")
                .append(r.successCount()).append(", errors=").append(r.errorCount()).append(")\n");
        sb.append("- **Overall Invariants:** ").append(r.allInvariantsPassed() ? "PASS" : "FAIL").append("\n\n");

        sb.append("## Latency (ms)\n\n");
        sb.append("| Min | p50 | p95 | p99 | p99.9 | Max | Mean |\n");
        sb.append("|---:|---:|---:|---:|---:|---:|---:|\n");
        sb.append(String.format(Locale.ROOT, "| %.3f | %.3f | %.3f | %.3f | %.3f | %.3f | %.3f |\n\n",
                r.latency().minMs(), r.latency().p50Ms(), r.latency().p95Ms(),
                r.latency().p99Ms(), r.latency().p999Ms(), r.latency().maxMs(), r.latency().meanMs()));

        sb.append("## HTTP Status Counts\n\n");
        sb.append("| Status | Count |\n|---|---:|\n");
        for (Map.Entry<String, Long> e : r.statusCounts().entrySet()) {
            sb.append("| ").append(e.getKey()).append(" | ").append(e.getValue()).append(" |\n");
        }
        sb.append("\n## Consistency Invariants\n\n");
        sb.append("| Invariant | Status | Expected | Actual | Detail |\n");
        sb.append("|---|---|---|---|---|\n");
        for (InvariantChecker.InvariantResult inv : r.invariants()) {
            sb.append("| `").append(inv.name()).append("` | ")
                    .append(inv.passed() ? "PASS" : "FAIL").append(" | ")
                    .append(inv.expected()).append(" | ")
                    .append(inv.actual()).append(" | ")
                    .append(inv.detail()).append(" |\n");
        }

        if (!r.notes().isEmpty()) {
            sb.append("\n## Tuning & Environment Notes\n\n");
            for (String note : r.notes()) {
                sb.append("- ").append(note).append("\n");
            }
        }
        return sb.toString();
    }

    public static void printConsole(LoadTestReport r, Path jsonPath, Path mdPath) {
        System.out.println("============================================================");
        System.out.println("MicroBank Load Test Summary [" + r.profile() + "] (" + r.transferMode() + ")");
        System.out.println("Target RPS: " + r.targetRps() + " | Achieved RPS: " + round2(r.actualAchievedRps()));
        System.out.println("Requests: " + r.totalRequests() + " | Success: " + r.successCount() + " | Errors: " + r.errorCount());
        System.out.println("Statuses: " + r.statusCounts());
        System.out.printf(Locale.ROOT,
                "Latency (ms): p50=%.3f p95=%.3f p99=%.3f p99.9=%.3f max=%.3f mean=%.3f%n",
                r.latency().p50Ms(), r.latency().p95Ms(), r.latency().p99Ms(),
                r.latency().p999Ms(), r.latency().maxMs(), r.latency().meanMs());
        System.out.println("Invariants:");
        for (InvariantChecker.InvariantResult inv : r.invariants()) {
            System.out.printf("  [%-4s] %-28s expected=%s actual=%s%n",
                    inv.passed() ? "PASS" : "FAIL", inv.name(), inv.expected(), inv.actual());
        }
        for (String note : r.notes()) {
            System.out.println("Note: " + note);
        }
        System.out.println("Reports written: " + jsonPath + " | " + mdPath);
        System.out.println("============================================================");
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    public record LoadTestReport(
            String timestamp,
            String profile,
            String baseUrl,
            String transferMode,
            int targetRps,
            double actualAchievedRps,
            double elapsedSeconds,
            long totalRequests,
            long successCount,
            long errorCount,
            Map<String, Long> statusCounts,
            LatencyRecorder.Snapshot latency,
            long uniqueCommittedTransfers,
            long duplicateReplaysSent,
            long ledgerEntriesBefore,
            long ledgerEntriesAfter,
            long correlationMatches,
            long correlationMismatches,
            long traceparentSent,
            boolean allInvariantsPassed,
            List<InvariantChecker.InvariantResult> invariants,
            List<String> notes
    ) {
        public static String nowIso() {
            return Instant.now().toString();
        }
    }
}
