# 🏗️ In-Depth System Design Track

> **Zero fluff. Zero boilerplate code. Pure production engineering knowledge.**
> Every module in this package dissects a real-world system from **first principles → capacity math → AWS architecture → failure modes → AI integration → hard trade-offs**.

---

## 🎯 Why This Package Exists

Most system design notes stop at *"put a Load Balancer, Redis, and Kafka."* That fails in real production and in senior/staff interviews.

Every design in this package strictly follows a **7-Stage Engineering Blueprint**:

1. **Scope & Hard Guarantees** — Exact functional/non-functional targets, SLOs, consistency guarantees, and compliance boundaries.
2. **Back-of-the-Envelope Capacity Calculation** — Real math for TPS, peak burst, bandwidth, storage (1–5 years), IOPS, Redis RAM, and DB sizing.
3. **AWS-Native Architecture & Service Selection** — Exact AWS services for every box, *why* that service was chosen, and *why* alternatives were rejected.
4. **Core Internals & Data Invariants** — Schemas/invariants, state machines, idempotency, locking, event guarantees, and consistency boundaries.
5. **AI System Design Angle** — How ML/LLM/AI components plug into the core distributed system without breaking latency, cost, or correctness SLOs.
6. **Failure Cases & Blast-Radius Control** — Concrete failure scenarios (timeouts, split-brain, poison pills, outages, out-of-order events, silent data drift) and exact recovery mechanisms.
7. **Trade-Off Matrix** — Every major architectural decision framed as **Option A vs Option B → What you gain → What you sacrifice → When to flip the decision**.

---

## 📚 Modules

| # | System | Core Focus | AWS Stack Highlights | AI Angle | Status |
|:---:|:---|:---|:---|:---|:---:|
| **01** | [**Payment Service**](./01_payment_service/README.md) | Zero-loss, zero-double-charge ledger, idempotency, PSP orchestration, webhooks, reconciliation | API Gateway, EKS/Fargate, Aurora PG, DynamoDB, ElastiCache Redis, MSK/SQS FIFO, KMS, Step Functions, S3 | Real-time fraud/risk scoring (SageMaker + Feature Store), shadow mode, fallback circuit breaker | ✅ Ready |
| **02** | **Distributed AI Inference & LLM Gateway** | PagedAttention, continuous batching, semantic cache, multi-model routing, token budgets | EKS GPU (g5/p4d), ALB, Redis, DynamoDB, CloudWatch, Kinesis | Guardrails, speculative decoding, failover across LLM providers | 🔜 Planned |
| **03** | **Real-Time Fraud & Anomaly Detection Platform** | Low-latency feature serving, streaming aggregations, model drift, human-in-the-loop | MSK, Managed Flink, SageMaker, ElastiCache, S3 Lakehouse | Graph neural nets / XGBoost ensembles, online vs offline feature parity | 🔜 Planned |
| **04** | **Enterprise Hybrid RAG & Knowledge Engine** | Chunking, dense+sparse retrieval, ACL filtering, reranking, citation grounding | OpenSearch Serverless, Bedrock/SageMaker, Aurora pgvector, SQS, S3 | Evaluation harnesses, hallucination mitigation, index freshness SLA | 🔜 Planned |
| **05** | **Flash-Sale Inventory & Order Orchestration** | Hot-key mitigation, Saga vs 2PC, oversell prevention, queue-based load leveling | API Gateway, ElastiCache, Aurora PG, DynamoDB, SQS, EventBridge | Demand-spike prediction & dynamic throttling | 🔜 Planned |

---

## 🧭 How to Study Each Module

- **Do not memorize boxes.** For every AWS service or pattern, ask: *"What breaks at 10x traffic or during a partial AZ outage?"*
- **Re-derive the capacity numbers** on paper first before reading the sizing conclusion.
- **Practice explaining failure modes out loud** — especially *ambiguous failures* (e.g., network timeout after submitting a payment where you don't know if money moved).
- **Focus on trade-offs** — there is no "best" architecture, only the least bad set of sacrifices for your SLOs and budget.
