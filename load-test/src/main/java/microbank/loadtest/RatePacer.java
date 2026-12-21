package microbank.loadtest;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Phaser;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongConsumer;

/**
 * Open-model arrival-rate pacer using Virtual Threads.
 * Schedules requests strictly by target arrival timestamps (with optional linear ramp-up)
 * independent of response times to avoid coordinated omission.
 */
public final class RatePacer {

    private RatePacer() {
    }

    public static PacingResult execute(int targetRps, int rampUpSeconds, int durationSeconds, LongConsumer work) {
        if (targetRps <= 0) throw new IllegalArgumentException("targetRps must be > 0");
        if (durationSeconds <= 0) throw new IllegalArgumentException("durationSeconds must be > 0");
        int safeRamp = Math.max(0, rampUpSeconds);

        long startNanos = System.nanoTime();
        long dispatched = 0;
        Phaser phaser = new Phaser(1);
        double nextArrivalSec = 0.0;
        double totalSeconds = safeRamp + (double) durationSeconds;

        try (ExecutorService vthreads = Executors.newVirtualThreadPerTaskExecutor()) {
            while (nextArrivalSec < totalSeconds) {
                double currentRps = instantRps(nextArrivalSec, targetRps, safeRamp);
                long intendedNanos = startNanos + (long) (nextArrivalSec * 1_000_000_000.0);
                parkUntil(intendedNanos);

                long seq = dispatched++;
                phaser.register();
                vthreads.execute(() -> {
                    try {
                        work.accept(seq);
                    } finally {
                        phaser.arriveAndDeregister();
                    }
                });

                nextArrivalSec += 1.0 / currentRps;
            }
            // Wait for all in-flight virtual thread requests to finish
            phaser.arriveAndAwaitAdvance();
        }

        long elapsedNanos = System.nanoTime() - startNanos;
        double elapsedSec = Math.max(0.001, elapsedNanos / 1_000_000_000.0);
        double sustainSec = Math.max(0.001, durationSeconds);
        return new PacingResult(dispatched, elapsedSec, dispatched / elapsedSec, sustainSec);
    }

    static double instantRps(double elapsedSeconds, int targetRps, int rampUpSeconds) {
        if (rampUpSeconds <= 0 || elapsedSeconds >= rampUpSeconds) {
            return targetRps;
        }
        double startRps = Math.max(1.0, targetRps * 0.05);
        double progress = Math.max(0.0, Math.min(1.0, elapsedSeconds / rampUpSeconds));
        return startRps + (targetRps - startRps) * progress;
    }

    private static void parkUntil(long deadlineNanos) {
        long remaining = deadlineNanos - System.nanoTime();
        while (remaining > 0) {
            if (remaining > 1_500_000L) {
                LockSupport.parkNanos(remaining - 500_000L);
            } else {
                Thread.onSpinWait();
            }
            remaining = deadlineNanos - System.nanoTime();
        }
    }

    public record PacingResult(
            long totalDispatched,
            double elapsedSeconds,
            double overallAchievedRps,
            double sustainedSeconds
    ) {
    }
}
