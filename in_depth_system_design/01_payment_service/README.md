# 01 — Payment Service System Design (In-Depth, AWS-Native)

> **Stripe / Razorpay / E-Commerce Checkout-Grade Architecture**
> **No fluff. No code.** Strictly: **Capacity Math → AWS Services → Invariants & Internals → AI Fraud/Risk System Design → Failure Cases → Trade-Offs**.

---

## 🎨 Visual Architecture Diagrams

> **Editable Draw.io Diagrams** *(open in VS Code Draw.io extension or [app.diagrams.net](https://app.diagrams.net))*:
> - [payment_aws_architecture.drawio](./assets/payment_aws_architecture.drawio) — Complete AWS-native architecture
> - [payment_lifecycle_failure_flow.drawio](./assets/payment_lifecycle_failure_flow.drawio) — State machine & failure recovery playbook

### 1. End-to-End AWS Payment Architecture
![AWS Payment Service Architecture](./assets/payment_aws_architecture.jpg)

### 2. Payment State Machine & Failure Recovery Flows
![Payment Lifecycle & Failure Recovery](./assets/payment_lifecycle_failure_flow.jpg)

---

## 📑 Table of Contents

1. [Scope, Invariants & Non-Functional Targets](#1-scope-invariants--non-functional-targets)
2. [Back-of-the-Envelope Capacity Calculation](#2-back-of-the-envelope-capacity-calculation)
3. [AWS Services Selection (And Why Alternatives Were Rejected)](#3-aws-services-selection-and-why-alternatives-were-rejected)
4. [High-Level Architecture & Request Flows](#4-high-level-architecture--request-flows)
5. [Core Internals: Idempotency, Ledger, State Machine & Reconciliation](#5-core-internals-idempotency-ledger-state-machine--reconciliation)
6. [AI System Design Angle: Real-Time Fraud & Risk Scoring](#6-ai-system-design-angle-real-time-fraud--risk-scoring)
7. [Failure Cases & Recovery Playbook (The Real Meat)](#7-failure-cases--recovery-playbook-the-real-meat)
8. [Deep Trade-Off Matrix](#8-deep-trade-off-matrix)
9. [Security, PCI-DSS & Multi-Region Resilience](#9-security-pci-dss--multi-region-resilience)
10. [Staff-Level Follow-Up Questions to Test Yourself](#10-staff-level-follow-up-questions-to-test-yourself)

---

## 1. Scope, Invariants & Non-Functional Targets

### In Scope
- **Pay-in (Customer → Merchant):** Authorization, Capture (single-step & two-step auth+capture), 3DS/UPI/Card rails.
- **Pay-out / Settlement (Platform → Merchant/Seller):** Batch settlement after clearing & fee deduction.
- **Refunds:** Full & partial refunds, idempotent refund execution.
- **Double-Entry Ledger:** Immutable, append-only source of truth for every cent/paisa moved.
- **Webhooks:** Inbound (from PSPs like Stripe/Adyen/Razorpay) and Outbound (to merchant systems).
- **Reconciliation:** Continuous matching of internal ledger vs PSP settlement reports vs bank statements.
- **Real-Time Fraud / Risk Engine (AI):** Inline scoring before calling the PSP.

### The 5 Non-Negotiable Financial Invariants
1. **Zero Double Charge:** A client retrying the same logical payment must *never* debit a customer twice.
2. **Zero Silent Money Loss:** No payment may stay stuck in limbo without a deterministic terminal state or reconciliation alert.
3. **Strict Conservation of Money:** For every ledger transaction, `SUM(debits) == SUM(credits)` — enforced inside a single ACID transaction.
4. **Immutability:** Never `UPDATE` or `DELETE` a ledger entry. Fix mistakes only via **compensating/reversal entries**.
5. **Auditability:** Every state change must trace back to an actor, timestamp, idempotency key, PSP reference ID, and correlation ID.

### SLO Targets (Production Baseline)
| Metric | Target | Notes |
|---|---|---|
| **Availability (Payment API)** | `99.99%` (~52.6 min/yr downtime) | Higher than downstream PSPs via smart multi-PSP failover |
| **Latency (Internal Orchestration, excl. PSP)** | `p95 < 120 ms`, `p99 < 250 ms` | Includes idempotency check, risk score (`< 30 ms`), DB commit |
| **End-to-End Charge Latency (incl. PSP)** | `p95 < 1.8 s`, `p99 < 4.0 s` | Dominated by card network / issuing bank |
| **Durability (Ledger)** | `99.999999999%` (11 nines) | Multi-AZ sync commit + cross-region backup/PITR |
| **RPO / RTO** | `RPO = 0` (intra-region), `< 1–5 s` (cross-region), `RTO < 15 min` | Zero lost committed transactions |
| **Reconciliation Discrepancy** | `< 0.001%` un-resolved > 24h | Anything > 0 triggers high-priority Ops investigation |

---

## 2. Back-of-the-Envelope Capacity Calculation

Assume a **large regional/global commerce platform** (like a major e-commerce / food-delivery / fintech marketplace).

### Step 1: Traffic Assumptions
- **Daily Active Paying Orders / Payments:** `10,000,000` (10M) successful payments/day
- **Retry / Failure / Auth-Attempt Multiplier:** `~1.3×` → `13M` payment attempts/day
- **Average Attempt TPS:**
  $$\text{Avg TPS} = \frac{13,000,000}{86,400} \approx 150 \text{ TPS}$$
- **Peak Multiplier (Flash Sale / Dinner Rush / Black Friday):** `15× – 20×`
  - **Normal Peak TPS:** `150 × 10 = 1,500 TPS`
  - **Extreme Event Peak TPS (Design Capacity):** `150 × 20 = 3,000 TPS`
- **Webhook Events per Payment:** `~3` (e.g., `authorized`, `captured`, `settled`, plus occasional `refunded`/`disputed`)
  - **Peak Inbound Webhook TPS:** `3,000 × 3 = 9,000` (smoothed over minutes by PSPs → design for `~5,000 TPS` webhook ingestion burst)
- **Read-to-Write Ratio:** `~5:1` (status polling, merchant dashboard queries, order lookup, refunds)
  - **Peak Read TPS:** `3,000 × 5 = 15,000 RPS`

### Step 2: Ledger Write Amplification
Every single payment creates multiple immutable ledger rows (double-entry):
- Example (Marketplace charge of \$100 with 2% platform fee):
  1. `DEBIT` Customer Receivable / PSP Clearing (`\$100`)
  2. `CREDIT` Merchant Payable (`\$98`)
  3. `CREDIT` Platform Fee Revenue (`\$2`)
- **Average Ledger Entries per Payment:** `~4` (including tax/discount/settlement legs)
- **Peak Ledger Row Inserts:** `3,000 TPS × 4 = 12,000 inserts/sec`
- **Additional Transactional Rows per Payment (same ACID commit):**
  - 1 `payments` row insert + ~2 state updates
  - 1 `payment_attempts` row insert
  - 1 `outbox_events` row insert
  - 1 `idempotency_keys` row insert (or DynamoDB)
- **Total Peak DB Write Operations:** `~25,000 – 30,000 write ops/sec` on the write path (easily handled by a scaled **Aurora PostgreSQL** writer with batching/partitioning, OR sharded by `merchant_id` / `tenant_id` once sustained > 15k–20k TPS!).

### Step 3: Storage Sizing (5-Year Retention — Regulatory Requirement)
- **Payment Record:** `~1 KB` (IDs, amounts in minor units, currency, status, metadata, PSP ref)
- **Ledger Entry:** `~400 bytes` × `4 entries` = `1.6 KB` per payment
- **Idempotency Record:** `~2 KB` (request hash + cached JSON response; **TTL 24–72h** in hot tier, archived to S3)
- **Audit / Webhook Payload Log:** `~3 KB` per payment (raw signed payload kept cold in S3)
- **Daily Hot DB Growth (Payments + Ledger):**
  $$13,000,000 \times (1 \text{ KB} + 1.6 \text{ KB}) \approx 33.8 \text{ GB/day}$$
  - **1 Year Hot + Warm Data:** `33.8 GB × 365 ≈ 12.3 TB/year`
  - **5 Years (with ~1.5× index & MVCC bloat overhead):** `~90 TB` total if kept blindly in one DB!
  - **Takeaway (Why this math matters immediately):** You **must** partition `ledger_entries` and `payments` by month (or `created_at` range), move partitions older than 6–12 months to **S3 Parquet (via Glue/Athena)** for compliance queries, and keep only the **hot working set (~6–12 TB)** inside Aurora!

### Step 4: Memory Sizing (Redis Idempotency + Locks + Hot Rate Limits)
- **Active Idempotency Keys (24-hour TTL):**
  - `13M attempts × 2 KB ≈ 26 GB` (if stored in Redis with response body).
  - **Smart Optimization:** Store only `(status, lock_owner, payment_id)` (`~128 bytes`) in Redis hot cache (`13M × 128 B ≈ 1.7 GB`), and keep the full cached JSON response in **DynamoDB** (TTL 48h) or Aurora. That slashes Redis RAM from `26 GB` to **`~4–8 GB` (including overhead)**!
- **Fraud Feature Cache (per user/card velocity counters):**
  - 20M active cards/users × ~256 B rolling window counters ≈ `~5 GB`
- **Total Redis Cluster Working Set:** `~16 GB` data → provision **3 shards × 1 primary + 1 replica (`cache.r7g.xlarge`, 26 GB each)** with < 50% utilization headroom.

### Step 5: Network Bandwidth
- Average API request + response payload: `~3 KB`
- Peak Ingress/Egress (APIs + Webhooks): `(3,000 + 5,000 + 15,000) × 3 KB ≈ 69 MB/s ≈ 552 Mbps`
- **Verdict:** Bandwidth is **NOT** the bottleneck for Payments. **Consistency, lock contention, hot accounts, and external PSP latency** are the real bottlenecks.

### Step 6: External PSP Connection Pool Math (Little's Law!)
This catches almost everyone in production:
- Peak payment charge rate: `3,000 TPS`
- Average PSP response time: `~1.0 sec` (can spike to `4.0 sec` during bank degradation)
- **Concurrent in-flight threads/connections held open** ($L = \lambda \times W$):
  - Normal: `3,000 × 1.0 s = 3,000` concurrent outbound connections
  - Bank slowdown (`4.0 s`): `3,000 × 4.0 s = 12,000` concurrent outbound connections!
- **Critical Lesson:** If your Payment API holds a **DB connection open** while waiting on the PSP (`1–4 s`), you will instantly exhaust HikariCP / RDS Proxy and take down the entire platform! **Never hold a DB transaction open during an external HTTP call.**

---

## 3. AWS Services Selection (And Why Alternatives Were Rejected)

| Layer | Chosen AWS Service | Why This Service? | Rejected Alternative & Why |
|---|---|---|---|
| **Edge / DDoS / WAF** | **CloudFront + AWS WAF + Shield Advanced** | Stops card-testing bot attacks, SQLi, L7 floods, and enforces geo/IP rules before hitting compute. | Direct ALB exposure: No L7 bot mitigation or edge rate limiting. |
| **API Edge** | **Amazon API Gateway (or ALB + Envoy/Kong on EKS)** | Request validation, mTLS for merchants/PSPs, per-tenant usage plans/throttling, IAM/JWT auth. | API Gateway alone has a 29s hard timeout & higher per-million cost at extreme scale — for ultra-high TPS, **ALB + Envoy** inside EKS wins on cost & control. |
| **Compute** | **Amazon EKS (or ECS Fargate)** | Stateless horizontal auto-scaling, fine-grained pod isolation (separate node groups for Core Payment vs Webhook vs Recon), Envoy sidecar mTLS. | **AWS Lambda** for core sync charge path: Cold starts + DB connection fan-out storms + less control over HTTP keep-alive pools to PSPs. *(Lambda IS great for async webhook fan-out / small glue jobs!)* |
| **Primary Ledger & Payment DB** | **Amazon Aurora PostgreSQL (Multi-AZ + RDS Proxy)** | True ACID transactions, strict `CHECK` constraints, partial unique indexes, `SELECT ... FOR UPDATE` where needed, `RPO = 0` intra-AZ quorum writes, storage auto-scales to 128 TB. | **DynamoDB as sole ledger DB**: Multi-item `TransactWriteItems` caps at 100 items, no ad-hoc SQL reconciliation/reporting, painful complex invariant queries. *(DynamoDB is awesome as a companion store!)* |
| **Hot Idempotency / Audit Events** | **Amazon DynamoDB (with TTL + Global Tables)** | Single-digit ms conditional writes (`attribute_not_exists`), automatic TTL expiry for 24–72h idempotency keys, painless multi-region replication for active-active idempotency check. | Storing 48h idempotency payloads forever in Aurora bloats WAL & vacuum overhead. |
| **Fast-Path Locking & Velocity Counters** | **Amazon ElastiCache for Redis (Valkey) Cluster** | Sub-ms atomic `SET NX EX`, sliding-window rate limits, real-time fraud velocity counters (e.g., "txns per card in last 5 min"). | Memcached: No atomic Lua scripts, no sorted sets/streams, no persistence/replication. |
| **Event Backbone (Internal)** | **Amazon MSK (Kafka) + Debezium CDC (Outbox)** | Replayable, high-throughput ordered log (partitioned by `payment_id` or `merchant_id`). Critical for ledger projections, analytics, merchant webhooks, fraud feedback loop. | Publishing directly to Kafka inside request code: Dual-write bug! Outbox + CDC guarantees atomicity with Aurora. |
| **Task Queues (Retries / Webhooks)** | **Amazon SQS (Standard / FIFO) + DLQ** | Managed exponential visibility backoff, dead-letter queue isolation, zero broker ops for independent retry consumers (outbound merchant webhooks, refund retries). | Using Kafka alone for delayed retries with varying per-message backoff creates painful retry-topic explosions. |
| **Orchestration / Recon** | **AWS Step Functions + ECS Batch Jobs** | Visual state-machine execution for multi-step settlement, payout approval, and daily 3-way reconciliation jobs with built-in retry/catch/timeout policies. | Cron scripts on a single EC2: Single point of failure, no audit trail, silent crashes. |
| **Secrets & Encryption (PCI)** | **AWS KMS + Secrets Manager + CloudHSM (if strict PCI)** | Envelope encryption (KEK/DEK), automatic rotation of PSP API keys & DB creds, strict IAM audit via CloudTrail. | Hardcoded env vars / static KMS-less keys: Instant PCI-DSS audit failure. |
| **Cold Archive / Recon Files** | **Amazon S3 (Object Lock / WORM) + Athena** | Immutable write-once-read-many (WORM) compliance storage for PSP settlement CSVs, 5+ year ledger parquet archives, disputable audit logs. | Keeping 7 years of raw payloads inside Aurora: 10× more expensive and degrades vacuum/index performance. |
| **AI / Fraud Scoring** | **Amazon SageMaker Real-Time Endpoint + Feature Store** | Low-latency (< 25 ms) inference, auto-scaling, shadow deployments, A/B testing, offline-to-online feature parity via S3 + DynamoDB/ElastiCache. | Calling an external LLM on the synchronous checkout path: 500ms–3s latency, non-deterministic, huge cost, outage risk! |

---

## 4. High-Level Architecture & Request Flows

### Synchronous Charge Flow (3-Phase Commit Separation)
The **golden rule** of payment architecture: **Never wrap an external network call inside a database transaction.**

```mermaid
sequenceDiagram
    autonumber
    participant C as Client / Checkout
    participant GW as WAF + API Gateway / ALB
    participant PAY as Payment Orchestrator
    participant IDEMP as Redis + DynamoDB (Idempotency)
    participant AI as SageMaker Fraud Engine
    participant DB as Aurora PostgreSQL (Ledger)
    participant PSP as External PSP (Stripe/Adyen/Bank)
    participant MSK as Outbox -> Debezium -> MSK

    C->>GW: POST /payments (Idempotency-Key: uuid)
    GW->>PAY: Validated Request + Auth Context
    PAY->>IDEMP: Conditional Acquire Key (request_hash)
    alt Key exists & COMPLETED
        IDEMP-->>PAY: Cached Response
        PAY-->>C: 200 OK (Same Response, Zero Double Charge)
    else Key exists & IN_PROGRESS
        IDEMP-->>PAY: In-Flight
        PAY-->>C: 409 Conflict / Retry-After
    end

    Note over PAY,AI: Phase 1 — Pre-Auth Risk & Persist INTENT
    PAY->>AI: Score Transaction (timeout 50ms, fail-open w/ rules)
    AI-->>PAY: risk_score = 0.12 (ALLOW)
    PAY->>DB: BEGIN TX -> Insert payment(PENDING_PSP) + attempt + outbox -> COMMIT

    Note over PAY,PSP: Phase 2 — External PSP Call (NO DB LOCK HELD!)
    PAY->>PSP: POST /charges (psp_idempotency_key = attempt_id)
    PSP-->>PAY: 200 AUTHORIZED / CAPTURED (psp_ref_id)

    Note over PAY,DB: Phase 3 — Finalize & Double-Entry Ledger
    PAY->>DB: BEGIN TX -> Guard status=PENDING_PSP -> Update CAPTURED + Insert Balanced Ledger Legs + Outbox -> COMMIT
    DB-->>MSK: CDC publishes payment.captured
    PAY->>IDEMP: Store final response (TTL 48h)
    PAY-->>C: 200 OK (CAPTURED)
```

---

## 5. Core Internals: Idempotency, Ledger, State Machine & Reconciliation

### 5.1 Two-Layer Idempotency (Client → You, AND You → PSP)
- **Layer 1 (Client → Payment Service):** Client sends `Idempotency-Key` (UUIDv4 scoped by `merchant_id`).
  - Also store a **SHA-256 hash of the canonical request payload**. If the client reuses the same key with a *different amount or currency*, reject immediately with `422 Unprocessable Entity` (bug/attack protection).
  - **Key State Machine:** `IN_PROGRESS` (lease TTL 60s) → `COMPLETED` (cached HTTP code + body).
  - Enforce `UNIQUE (merchant_id, idempotency_key)` in DB/DynamoDB — Redis is only a fast-path optimization, *never* the sole correctness lock.
- **Layer 2 (Payment Service → PSP):** Always pass your immutable internal `attempt_id` as the PSP's idempotency key (`Idempotency-Key` header in Stripe/Adyen). If your retry reaches the PSP after a network blip, the PSP deduplicates it on their side.

### 5.2 Double-Entry Ledger Invariants
Instead of `UPDATE accounts SET balance = balance - 100` (which loses history, invites race conditions, and is impossible to audit):
- Maintain `ledger_accounts` (Asset, Liability, Revenue, Expense, Clearing accounts) and immutable `ledger_entries`.
- Every financial movement is a **`journal_transaction`** with 2+ legs where:
  - Debits and Credits are stored as **signed integer minor units** (`BIGINT`, e.g., `10050` for `\$100.50` — **NEVER `FLOAT`/`DOUBLE`**!).
  - Every leg carries an explicit `currency` (ISO 4217). Multi-currency FX conversions route through an explicit FX clearing account.
  - **Single Transaction Guarantee:** Insert `journal_transaction` + all `ledger_entries` in one ACID commit.
- **Avoiding the Hot Account Bottleneck:**
  - A platform fee account (`platform_fee_revenue`) or giant merchant account gets hammered by thousands of writes/sec.
  - **Solution:** Do **not** synchronously update a single balance row per transaction! Either:
    - **Shard the hot ledger account** into `N` sub-accounts (e.g., 16–64 buckets: `platform_fee_revenue_00..31`) and sum on read/settlement, **OR**
    - **Append-only entries + Async Materialized Balance View** (update cached balance in batches every 1–5s for dashboards; compute exact balance from latest snapshot + delta entries only when strict withdrawal check is needed).

### 5.3 Strict Monotonic Payment State Machine
Enforce transitions in the DB layer via conditional `UPDATE`:
```sql
UPDATE payments
SET status = 'CAPTURED', version = version + 1, updated_at = NOW()
WHERE payment_id = $1 AND status IN ('PENDING_PSP', 'AUTHORIZED');
```
If `rows_affected == 0`, either:
- It already transitioned to `CAPTURED` (idempotent duplicate webhook — safely ack `200 OK`!), OR
- It's an illegal backward transition (e.g., late `AUTHORIZED` arriving after `REFUNDED` — **ignore and log metric**).

**Valid State Graph:**
- `CREATED` → `RISK_BLOCKED` (terminal) | `PENDING_PSP`
- `PENDING_PSP` → `AUTHORIZED` | `CAPTURED` | `FAILED` | `UNKNOWN_TIMEOUT`
- `UNKNOWN_TIMEOUT` → `AUTHORIZED` | `CAPTURED` | `FAILED` *(resolved only by PSP Status Query, Webhook, or Reconciliation)*
- `AUTHORIZED` → `CAPTURED` | `VOIDED` | `EXPIRED`
- `CAPTURED` → `SETTLED` | `PARTIALLY_REFUNDED` | `REFUNDED` | `DISPUTED`
- `DISPUTED` → `DISPUTE_WON` | `DISPUTE_LOST` *(triggers compensating ledger reversal)*

### 5.4 Transactional Outbox + Debezium CDC (Solving Dual-Write)
- **Bug if naive:** Commit payment to Aurora, then call `kafka.send()`. If the pod crashes between commit and send, downstream systems (Order Service, Notification, Analytics, Fraud Feedback) **never learn** the payment succeeded.
- **Fix:** Write the event row into an `outbox_events` table **inside the same Aurora ACID transaction** as the payment & ledger update. **Debezium (Kafka Connect on MSK)** tails PostgreSQL's WAL (logical replication slot) and publishes reliably to MSK topics with at-least-once delivery. Consumers are strictly idempotent using `event_id`.

### 5.5 Webhook Handling (Inbound & Outbound)
**Inbound (PSP → Us):**
- Verify **HMAC-SHA256 signature** + **timestamp freshness** (reject > 5 min old to stop replay attacks).
- Respond `200 OK` **fast** (`< 200 ms`) after writing the raw event durably to SQS/DB — never do heavy processing synchronously before acking, or the PSP will storm you with retries!
- Treat webhooks as **unreliable notifications, not guaranteed truth**: Always allow out-of-order, duplicate, or missing delivery.

**Outbound (Us → Merchant):**
- Sign payloads with merchant's webhook secret (HMAC) so merchants can verify authenticity.
- Deliver via **SQS worker pool** with exponential backoff + jitter (e.g., 5s, 30s, 2m, 15m, 1h, 6h up to 24h) → move to DLQ and expose manual replay in dashboard.
- **Blast Radius Isolation:** Use per-merchant rate limits / circuit breakers so one slow merchant returning `504` cannot exhaust your webhook worker pool for everyone else.

### 5.6 3-Way Reconciliation (Your Final Safety Net)
No distributed system is immune to subtle bugs. Reconciliation runs **hourly** (real-time API pull for stuck `UNKNOWN_TIMEOUT` rows) and **daily (T+1)** (batch CSV/MT940 files from PSP & Bank dropped in S3):
1. **Internal Ledger** ↔ **PSP Settlement Report**: Detects orphan charges (PSP charged, DB missed it) or phantom successes (DB says captured, PSP has no record).
2. **PSP Settlement Report** ↔ **Bank Statement**: Detects missing/delayed payouts, FX slippage, and unexpected PSP fee deductions.
3. **Auto-Remediation Policy:**
   - Stuck `UNKNOWN_TIMEOUT` + PSP confirms `CAPTURED` → auto-advance state machine + write ledger entry.
   - Amount mismatch or duplicate PSP debit → **DO NOT auto-fix**; page Ops / create Reconciliation Exception ticket + freeze affected payout.

---

## 6. AI System Design Angle: Real-Time Fraud & Risk Scoring

This is where classic distributed systems meet **production AI system design**. Fraud detection must catch **card testing, account takeover, stolen cards, friendly fraud, and velocity abuse** without blocking legitimate buyers or violating the checkout latency SLO.

### Architectural Design
```mermaid
flowchart LR
    REQ["Payment Request"] --> R_RULE["Fast Rule Engine<br/>(Blocklists, Velocity, Geo)<br/>< 5 ms"]
    R_RULE --> FEAT["Feature Fetcher<br/>ElastiCache Redis + Feature Store<br/>< 10 ms"]
    FEAT --> MODEL["SageMaker Real-Time Endpoint<br/>(XGBoost / LightGBM Ensemble)<br/>< 20 ms"]
    MODEL --> DEC{"Decision Policy"}
    DEC -->|"< 0.30"| ALLOW["ALLOW (Proceed to PSP)"]
    DEC -->|"0.30 - 0.75"| STEPUP["STEP-UP (Trigger 3DS / OTP)"]
    DEC -->|"> 0.75"| BLOCK["BLOCK (Decline)"]
    ALLOW -.-> FB["Async Feedback Loop<br/>(MSK -> S3 Lakehouse -> Chargeback Labels)"]
    FB -.-> TRAIN["Offline Retraining +<br/>Shadow Mode Validation"]
    TRAIN -.-> MODEL
```

### Critical AI Engineering Decisions & Failure Handling
1. **Why Tabular ML (XGBoost/LightGBM) inline instead of an LLM?**
   - Strict latency budget: **`< 30 ms` p99** end-to-end.
   - Deterministic, calibrated probabilities (`0.00–1.00`) and explainable SHAP reason codes (required for compliance & dispute appeals).
   - **Where LLMs *DO* fit (Async only):** Summarizing complex merchant dispute evidence packets, triaging Ops fraud review queues, explaining anomaly clusters, and extracting structured fields from chargeback PDFs.
2. **Hard Timeout + Graceful Fallback (Circuit Breaker):**
   - Wrap the SageMaker call with a **`50 ms` hard timeout**.
   - If the AI endpoint slows down or crashes: **Do NOT fail all checkouts!** Fall back to a deterministic **Rule-Based Heuristic Policy**:
     - Small ticket (`< \$50`), known trusted user → **Fail-Open (Allow)** to protect revenue.
     - High ticket (`> \$500`), new device / high-risk geo / velocity spike → **Step-Up to 3DS/OTP** (shifts liability to issuing bank!).
3. **Training-Serving Skew Prevention:**
   - Use **SageMaker Feature Store** (or shared Flink streaming logic) so features computed during real-time checkout (e.g., `txns_by_card_last_1h`, `distinct_ips_last_24h`, `amount_zscore_vs_user_avg`) match offline training exactly.
4. **Delayed Labels Problem (Chargebacks Take 30–120 Days!):**
   - Fraud labels arrive weeks later via chargeback webhooks.
   - **Handling:** Use **short-term proxy signals** (bank declines, manual review overrides, reported stolen cards) for faster iteration, while evaluating model precision/recall carefully across **time-sliced cohorts** (never random train/test split — that causes future data leakage!).
5. **Shadow Mode & Champion-Challenger Rollouts:**
   - Always deploy new fraud models in **shadow mode** first (scores live traffic, logs decisions to S3/MSK, zero customer impact) to measure false-positive rate (lost good revenue!) before ramping traffic 5% → 25% → 100%.

---

## 7. Failure Cases & Recovery Playbook (The Real Meat)

| # | Failure Case | What Breaks If Naive | Production Fix & Recovery |
|---|---|---|---|
| **1** | **Client double-clicks / mobile network drops after pressing "Pay"** | Customer gets charged **twice**; support nightmare + chargeback fees. | Layer-1 `Idempotency-Key` + payload hash + DB `UNIQUE (merchant_id, idempotency_key)`. Second call returns exact cached response or `409 IN_PROGRESS`. |
| **2** | **PSP call times out (Read Timeout after 3–5s)** | You don't know if the bank debited the card! Blindly retrying without a key double-charges; blindly marking `FAILED` loses revenue. | **Never assume timeout = failure.** Mark payment `UNKNOWN_TIMEOUT`, keep order in pending state, enqueue async **PSP Status Inquiry** (exponential backoff) + wait for webhook. If retrying, use the **exact same `psp_idempotency_key`**. |
| **3** | **DB connection held during slow PSP call** | Bank takes 4s → all HikariCP / RDS Proxy connections block → **entire Payment Service goes down** (even status reads). | Strict **3-phase separation**: TX1 commits `PENDING_PSP` (< 10ms) → HTTP call to PSP with **no DB connection held** → TX2 commits final status + ledger (< 10ms). |
| **4** | **Pod crashes after PSP succeeds, before Phase-3 DB commit** | Customer's card was charged, internal DB still says `PENDING_PSP`. Order is never fulfilled! | Next retry/webhook reconciles against `psp_ref_id`. If no webhook arrives, hourly **Reconciliation Job** scans `PENDING_PSP` older than `T` (e.g., 5 min), queries PSP API, finds `CAPTURED`, and completes Phase-3 commit. |
| **5** | **Webhook arrives before Phase-2 HTTP response returns (Race)** | Webhook handler tries to transition `PENDING_PSP` → `CAPTURED` while sync thread also tries to finalize. | Both use the same **conditional monotonic UPDATE** (`WHERE status = 'PENDING_PSP'`). Winner commits & writes ledger; loser gets `0 rows affected` and safely returns idempotent success. |
| **6** | **Out-of-order / duplicate webhooks** | Late `AUTHORIZED` overwrites `CAPTURED` or `REFUNDED`, corrupting order state and ledger. | Store `psp_event_id` for dedup + enforce **strict forward-only state machine** inside DB `UPDATE`. Never allow backward transitions. |
| **7** | **PSP Outage (e.g., Stripe / Razorpay returns 503 for 15 min)** | Checkout conversion drops to **0%**. | **Smart Payment Router + Circuit Breaker** (Envoy/Resilience4j): When error rate > 5% over 30s window, open circuit and dynamically route new *token/network-compatible* traffic to Secondary PSP (e.g., Adyen/PayU). **Do NOT fail over mid-flight `UNKNOWN_TIMEOUT` charges** to a second PSP (that double-charges!). |
| **8** | **DB Commit succeeds, Kafka publish fails (Dual-Write Gap)** | Order Service never ships paid item; merchant never receives settlement event. | **Transactional Outbox + Debezium CDC** reading Aurora WAL. Zero chance of losing an event after DB commit. |
| **9** | **Hot Merchant / Platform Fee Account Lock Contention** | Flash sale causes 2,000 TPS to lock the exact same balance row in PostgreSQL → lock waits & timeouts cascade. | Append-only ledger (no balance row `UPDATE` on charge path) + **sharded sub-accounts** (32–64 buckets) + async materialized balance rollups. |
| **10** | **Partial Refund Race Condition** | User triggers two concurrent `\$60` refunds on a `\$100` payment → total refunded `\$120`! | Lock the parent `payments` row (`SELECT ... FOR UPDATE`) *inside* the refund initiation TX, verify `refunded_amount + new_refund <= captured_amount`, reserve the amount atomically, then call PSP with unique `refund_idempotency_key`. |
| **11** | **Poison Pill in Webhook / MSK Consumer** | Malformed event crashes consumer repeatedly → Kafka consumer lag explodes to millions → all payment events stall. | Bounded retries (e.g., 3–5 attempts) with exponential backoff → route failing message to **DLQ** with full error metadata + trigger alert; healthy traffic keeps flowing. |
| **12** | **Fraud AI Endpoint Outage / High Latency Spike** | Every legitimate checkout stalls waiting for SageMaker → massive revenue loss. | `50 ms` hard timeout + **Circuit Breaker** → graceful fallback to deterministic rule engine (fail-open for low-risk/small tickets, **3DS step-up** for high-risk/large tickets). |
| **13** | **Chargeback / Dispute After Settlement** | Platform already paid out merchant; bank claws back money from platform. | Maintain a **rolling reserve / settlement hold window** (e.g., T+2 to T+7 for risky/new merchants) + compensating ledger entries moving funds to a `dispute_receivable` account. |
| **14** | **Clock Skew / Replay Attack on Webhooks** | Attacker captures a valid webhook or client request and replays it later. | Reject webhooks with timestamp drift > `5 min` + validate HMAC signature + deduplicate by `psp_event_id` in durable store. |

---

## 8. Deep Trade-Off Matrix

| Decision | Option A | Option B | What You Gain / Sacrifice | Our Verdict & When to Flip |
|---|---|---|---|---|
| **Consistency Model** | **Strong Consistency (ACID Aurora)** | Eventual Consistency (NoSQL + Async) | **Gain:** Zero double-spend, exact ledger math, strict constraints. **Sacrifice:** Higher write scaling complexity past ~20k TPS, cross-region write latency. | **ACID for Ledger & State Transitions.** Eventual consistency *only* for dashboards, notifications, and analytics projections. |
| **Checkout Flow** | **Sync Auth+Capture** | **Two-Step Auth then Capture** | **Sync:** Simpler UX & faster settlement (digital goods). **Two-Step:** Reserve funds first, capture on fulfillment/shipping (physical goods, hotels, rides) — avoids refund fees if out-of-stock! | Depends on product: Use **Two-Step** when fulfillment can fail or amount changes (tips/surge); **Sync** for instant digital goods. |
| **DB Sharding** | **Single Scaled Aurora Primary + Partitioning** | **Early Horizontal Sharding (by `merchant_id`)** | **Single + Partitioning:** Far simpler ACID, cross-merchant reconciliation, zero distributed txns. **Sharding:** Infinite write scale, blast-radius isolation per shard. | Start **unsharded** with time-partitioning until sustained writes approach **~15k–20k TPS**. Only shard horizontally when measured lock/WAL limits require it. |
| **PSP Strategy** | **Single PSP (Stripe only)** | **Multi-PSP Orchestration** | **Single:** Lower eng effort, simpler recon, better volume discounts. **Multi:** Higher auth rates (+1–3%), outage survival, local rail coverage — *huge* recon/tokenization complexity. | Start **Single PSP** at low scale; move to **Multi-PSP** once revenue loss from 15 min outage > cost of running an orchestration/recon layer. |
| **Fraud Fallback** | **Fail-Closed (Block on AI failure)** | **Fail-Open + Rules / 3DS Step-Up** | **Fail-Closed:** Zero fraud leakage during outage, but **100% revenue loss**! **Fail-Open + Step-Up:** Keeps good buyers paying; slightly higher fraud risk or friction on high-ticket orders. | **Always Fail-Open with Rules & 3DS Step-Up** for high-value/risky orders. |
| **Multi-Region** | **Active-Passive (Warm Standby)** | **Active-Active (Multi-Region Writes)** | **Active-Passive:** Strong consistency, simpler ledger, `RTO 5–15 min`. **Active-Active:** Near-zero failover downtime & low local latency, *brutal* cross-region conflict/double-spend risk. | **Active-Passive per region** with cell-based pinning (pin each merchant/user region to one primary region) beats global active-active for financial ledgers. |
| **PCI Scope** | **Store raw PAN/CVV in our own CloudHSM Vault** | **PSP Client-Side Tokenization / Hosted Fields** | **Own Vault:** Total PSP portability & control, *but* brutal PCI-DSS Level 1 audit cost. **Tokenization:** Raw card numbers **never touch your servers** → 10× cheaper/faster compliance. | **Use Tokenization / Network Tokens** unless you *are* a PSP. |

---

## 9. Security, PCI-DSS & Multi-Region Resilience

- **Zero Raw Card Data (PAN/CVV) on Payment Servers:** Use client-side SDK/hosted fields that send card details directly to a PCI-compliant vault/PSP and return an opaque `payment_method_token`. Never log tokens, auth headers, or PII in application logs/traces.
- **Zero-Trust Internal Networking:** Private VPC subnets for EKS/Aurora/Redis/MSK (no public IPs), **mTLS** via service mesh between internal microservices, strict least-privilege IAM roles per service (Ledger Service cannot call outbound internet; only PSP Egress Gateway can!).
- **Encryption:** TLS 1.3 in transit; KMS envelope encryption at rest for Aurora, DynamoDB, MSK, and S3 Object Lock.
- **Immutable Audit Logs:** Stream every sensitive action (refund approval, payout override, key rotation) to a separate security AWS account with S3 Object Lock (Governance/Compliance mode).
- **Cell-Based Blast Radius (Advanced Scale):** Partition tenants/merchants into isolated regional **cells** (each with its own compute + Aurora writer + Redis). A poison-pill deployment or noisy merchant in Cell A physically cannot touch Cell B.

---

## 10. Staff-Level Follow-Up Questions to Test Yourself

1. **You get a `504 Gateway Timeout` from Stripe on a `\$5,000` charge. Walk through the exact sequence of actions for the next 60 seconds, 5 minutes, and 24 hours.**
2. **How do you prevent a malicious client from passing the *same* `Idempotency-Key` with a modified lower amount (`\$10` instead of `\$1,000`)?**
3. **Your platform runs a flash sale and a single mega-merchant generates 3,000 TPS. Aurora CPU spikes to 95% due to row lock waits even though you have plenty of disk IOPS. Which row is contended and how do you eliminate it without losing strict ACID?**
4. **Why can't you just use `SELECT ... FOR UPDATE` on a `payments` row while calling the PSP, and what breaks first if you do?**
5. **Your SageMaker fraud model accuracy drops silently by 15% over 2 weeks (concept drift during holiday season). How do you detect this when true chargeback labels take 45–90 days to arrive?**
6. **If you migrate from Single-PSP to Multi-PSP, what breaks in your tokenization strategy and how do Network Tokens / PCI Vault solve vendor lock-in?**

---

*Next recommended module in this track: **02 — Distributed AI Inference & LLM Gateway (Coming Next)**.*
