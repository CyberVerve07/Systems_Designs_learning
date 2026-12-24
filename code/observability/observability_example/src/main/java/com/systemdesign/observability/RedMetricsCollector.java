package com.systemdesign.observability;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * Thread-safe RED Metrics Collector (Rate, Errors, Duration P50/P95/P99).
 */
public class RedMetricsCollector {

    private final LongAdder totalRequests = new LongAdder();
    private final LongAdder errorRequests = new LongAdder();
    private final List<Long> latenciesMs = Collections.synchronizedList(new ArrayList<>());

    public void record(long durationMs, boolean isError) {
        totalRequests.increment();
        if (isError) {
            errorRequests.increment();
        }
        latenciesMs.add(durationMs);
    }

    public double errorRatePercent() {
        long total = totalRequests.sum();
        return total == 0 ? 0.0 : (errorRequests.sum() * 100.0) / total;
    }

    public long percentile(double p) {
        List<Long> snapshot;
        synchronized (latenciesMs) {
            if (latenciesMs.isEmpty()) {
                return 0L;
            }
            snapshot = new ArrayList<>(latenciesMs);
        }
        Collections.sort(snapshot);
        int index = (int) Math.ceil((p / 100.0) * snapshot.size()) - 1;
        return snapshot.get(Math.max(0, Math.min(index, snapshot.size() - 1)));
    }

    public void printSummary(String serviceName) {
        System.out.printf("[%s RED Metrics] total=%d | errors=%d (%.2f%%) | P50=%dms | P95=%dms | P99=%dms%n",
                serviceName, totalRequests.sum(), errorRequests.sum(), errorRatePercent(),
                percentile(50), percentile(95), percentile(99));
    }
}
