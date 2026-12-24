# 📡 Day 15: Production Observability — Distributed Tracing, Metrics & SLOs

> **Production Reality:** In a 50-microservice architecture, *"The checkout API is slow"* is useless unless you know **which** downstream service, database query, or Kafka consumer lag caused the P99 spike. Observability rests on **Three Pillars**: **Metrics**, **Logs**, and **Distributed Traces**.

---

## 📌 Table of Contents
1. [The Three Pillars of Observability](#1-the-three-pillars-of-observability)
2. [Distributed Tracing (`TraceId`, `SpanId` & Context Propagation)](#2-distributed-tracing-traceid-spanid--context-propagation)
3. [Production Metrics Frameworks (RED & USE)](#3-production-metrics-frameworks-red--use)
4. [SLIs, SLOs, SLAs & Error Budgets](#4-slis-slos-slas--error-budgets)
5. [Alerting Best Practices (No Pager Fatigue)](#5-alerting-best-practices-no-pager-fatigue)

---

## 1. The Three Pillars of Observability

| Pillar | What It Answers | Tools | Storage Cost |
|---|---|---|---|
| **Metrics** | *"Is something broken right now? What is the P99 latency?"* | Prometheus, Micrometer, Datadog | Low (time-series numbers) |
| **Logs** | *"What exact error happened on Order #991?"* | ELK / OpenSearch, Loki (JSON structured logs) | High (text volume) |
| **Traces** | *"Where did 1.8s of latency go across 6 microservices?"* | OpenTelemetry, Jaeger, Tempo, Zipkin | Medium (head/tail sampled) |

---

## 2. Distributed Tracing (`TraceId`, `SpanId` & Context Propagation)

Every incoming request at the API Gateway is assigned a globally unique **`traceparent`** header (W3C Trace Context standard):

```text
traceparent: 00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01
                └──────────────┬───────────────┘ └──────┬───────┘
                            TraceId                  SpanId
```

```mermaid
sequenceDiagram
    autonumber
    participant Client
    participant GW as API Gateway
    participant Order as Order Service
    participant DB as PostgreSQL
    participant Kafka as Kafka (order-events)
    participant Notify as Notification Service

    Client->>GW: POST /orders
    Note over GW: Creates TraceId=T1, Span=S1
    GW->>Order: HTTP + traceparent(T1, S1)
    Note over Order: Creates Child Span S2 (parent=S1)
    Order->>DB: INSERT order (Span S3, parent=S2, 12ms)
    Order->>Kafka: Publish + Header(traceparent=T1,S2)
    Order-->>GW: 201 Created
    Kafka->>Notify: Consume Event (Async)
    Note over Notify: Creates Child Span S4 (parent=S2)
```

### Golden Rule for Logs:
Always inject `traceId` and `spanId` into **MDC (Mapped Diagnostic Context)** in Spring Boot/SLF4J so every log line is JSON-searchable by `traceId`!

---

## 3. Production Metrics Frameworks (RED & USE)

### RED Method (For Request-Driven Microservices)
- **R**ate: Requests per second (RPS)
- **E**rrors: Failed requests per second (HTTP 5xx rate)
- **D**uration: Latency distribution (**P50, P95, P99** — *never* average!)

### USE Method (For Infrastructure: CPU, RAM, Disk, Kafka, DB)
- **U**tilization: % of resource busy (e.g., DB CPU at 85%)
- **S**aturation: Queue depth / waiting work (e.g., HikariCP pending connections, Kafka consumer lag)
- **E**rrors: Hardware/network packet drops or OOM kills

---

## 4. SLIs, SLOs, SLAs & Error Budgets

| Term | Meaning | Example |
|---|---|---|
| **SLI (Indicator)** | Measurable metric | `% of HTTP requests returning < 200ms and non-5xx` |
| **SLO (Objective)** | Internal engineering target | `99.9%` availability over a rolling 30-day window |
| **SLA (Agreement)** | External legal contract with penalties | `99.5%` uptime (else customer credits) |
| **Error Budget** | $100\% - \text{SLO}$ | At `99.9%` SLO, you can afford **43.2 minutes** of downtime/month! |

> **Why Error Budgets Matter:** If your team still has Error Budget left, ship features fast. If Error Budget is exhausted (`0%` left), **freeze new features** and focus 100% on reliability & tech debt!

---

## 5. Alerting Best Practices (No Pager Fatigue)
1. **Page on Symptoms, Not Causes:** Page when *P99 checkout latency > 500ms* or *5xx error rate > 1%*, **not** because CPU hit 75% on one pod.
2. **Multi-Window Burn Rate Alerts:** Alert if you're burning >2% of your monthly error budget in 1 hour (fast burn) or >5% in 6 hours (slow burn).
3. **Every Alert Must Have a Runbook:** An alert without a remediation link is noise.
