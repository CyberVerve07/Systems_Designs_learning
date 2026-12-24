package com.systemdesign.observability;

import java.util.UUID;

/**
 * Minimal W3C Trace Context (traceparent) carrier for propagating TraceId & SpanId
 * across microservices and async message boundaries.
 */
public final class TraceContext {

    private static final ThreadLocal<TraceContext> CURRENT = new ThreadLocal<>();

    private final String traceId;
    private final String spanId;
    private final String parentSpanId;

    private TraceContext(String traceId, String spanId, String parentSpanId) {
        this.traceId = traceId;
        this.spanId = spanId;
        this.parentSpanId = parentSpanId;
    }

    public static TraceContext startRootTrace() {
        String traceId = UUID.randomUUID().toString().replace("-", "");
        String spanId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        TraceContext ctx = new TraceContext(traceId, spanId, null);
        CURRENT.set(ctx);
        return ctx;
    }

    public static TraceContext startChildSpan(String traceparentHeader) {
        String[] parts = traceparentHeader.split("-");
        String traceId = parts[1];
        String parentSpanId = parts[2];
        String childSpanId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        TraceContext ctx = new TraceContext(traceId, childSpanId, parentSpanId);
        CURRENT.set(ctx);
        return ctx;
    }

    public String toTraceparentHeader() {
        return "00-" + traceId + "-" + spanId + "-01";
    }

    public static TraceContext current() {
        return CURRENT.get();
    }

    public static void clear() {
        CURRENT.remove();
    }

    public String getTraceId() {
        return traceId;
    }

    public String getSpanId() {
        return spanId;
    }

    public String getParentSpanId() {
        return parentSpanId;
    }
}
