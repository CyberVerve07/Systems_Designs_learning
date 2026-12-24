package com.systemdesign.observability;

import java.util.concurrent.ThreadLocalRandom;

public class ObservabilityDemo {

    public static void main(String[] args) {
        RedMetricsCollector metrics = new RedMetricsCollector();

        // 1. Simulate 100 requests with W3C Trace Context propagation
        for (int i = 0; i < 100; i++) {
            TraceContext gatewaySpan = TraceContext.startRootTrace();
            String traceparent = gatewaySpan.toTraceparentHeader();

            // Downstream Order Service extracts traceparent and starts a child span
            TraceContext orderSpan = TraceContext.startChildSpan(traceparent);
            long latencyMs = (i % 25 == 0)
                    ? ThreadLocalRandom.current().nextLong(220, 480) // P99 tail latency spike
                    : ThreadLocalRandom.current().nextLong(10, 45);
            boolean failed = (i % 33 == 0);
            metrics.record(latencyMs, failed);

            if (i < 3) {
                System.out.printf("Structured Log -> traceId=%s spanId=%s parentSpanId=%s latency=%dms error=%s%n",
                        orderSpan.getTraceId(), orderSpan.getSpanId(), orderSpan.getParentSpanId(), latencyMs, failed);
            }
            TraceContext.clear();
        }

        System.out.println();
        metrics.printSummary("order-service");
    }
}
