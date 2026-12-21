package microbank.loadtest;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/**
 * Thread-safe latency sample recorder emitting exact percentiles in milliseconds.
 * Bounds memory to maxSamples so sustained high-RPS runs cannot OOM on 16 GB hosts.
 */
public class LatencyRecorder {
    private final long[] samplesNanos;
    private final AtomicInteger index = new AtomicInteger(0);
    private final LongAdder count = new LongAdder();
    private final LongAdder totalNanos = new LongAdder();
    private final java.util.concurrent.atomic.AtomicLong minNanos = new java.util.concurrent.atomic.AtomicLong(Long.MAX_VALUE);
    private final java.util.concurrent.atomic.AtomicLong maxNanos = new java.util.concurrent.atomic.AtomicLong(0L);

    public LatencyRecorder(int maxSamples) {
        this.samplesNanos = new long[Math.max(1000, maxSamples)];
    }

    public LatencyRecorder() {
        this(500_000);
    }

    public void recordNanos(long latencyNanos) {
        long safe = Math.max(0L, latencyNanos);
        count.increment();
        totalNanos.add(safe);
        minNanos.accumulateAndGet(safe, Math::min);
        maxNanos.accumulateAndGet(safe, Math::max);

        int slot = index.getAndIncrement();
        if (slot < samplesNanos.length) {
            samplesNanos[slot] = safe;
        } else {
            // Deterministic ring overwrite after capacity for bounded memory
            samplesNanos[Math.floorMod(slot, samplesNanos.length)] = safe;
        }
    }

    public Snapshot snapshot() {
        long totalCount = count.sum();
        if (totalCount == 0) {
            return new Snapshot(0, 0, 0, 0, 0, 0, 0, 0);
        }
        int stored = (int) Math.min(index.get(), samplesNanos.length);
        long[] copy = Arrays.copyOf(samplesNanos, stored);
        Arrays.sort(copy);
        return new Snapshot(
                totalCount,
                toMillis(minNanos.get()),
                percentileMillis(copy, 50.0),
                percentileMillis(copy, 95.0),
                percentileMillis(copy, 99.0),
                percentileMillis(copy, 99.9),
                toMillis(maxNanos.get()),
                toMillis(totalNanos.sum() / (double) totalCount)
        );
    }

    private static double percentileMillis(long[] sorted, double p) {
        if (sorted.length == 0) return 0.0;
        int idx = (int) Math.ceil((p / 100.0) * sorted.length) - 1;
        idx = Math.max(0, Math.min(sorted.length - 1, idx));
        return toMillis(sorted[idx]);
    }

    private static double toMillis(double nanos) {
        return Math.round((nanos / 1_000_000.0) * 1000.0) / 1000.0;
    }

    public record Snapshot(
            long count,
            double minMs,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            double p999Ms,
            double maxMs,
            double meanMs
    ) {
    }
}
