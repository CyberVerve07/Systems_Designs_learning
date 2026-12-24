# 📜 Event Sourcing — System Design & Spring Boot Architecture

> **Core Idea:** Instead of overwriting the current state in a database (`UPDATE accounts SET balance = 500`), store **every state change as an immutable, append-only sequence of Domain Events** (`AccountCreated`, `MoneyDeposited(+1000)`, `MoneyWithdrawn(-500)`).

---

## 📌 Table of Contents
1. [Traditional CRUD vs Event Sourcing](#1-traditional-crud-vs-event-sourcing)
2. [Core Building Blocks](#2-core-building-blocks)
3. [Event Store Schema & Optimistic Concurrency](#3-event-store-schema--optimistic-concurrency)
4. [Aggregate Rehydration & Snapshots](#4-aggregate-rehydration--snapshots)
5. [Event Sourcing + CQRS Projection Pipeline](#5-event-sourcing--cqrs-projection-pipeline)
6. [Time-Travel Debugging & Schema Evolution (Upcasting)](#6-time-travel-debugging--schema-evolution-upcasting)
7. [When to Use (and When NOT to Use)](#7-when-to-use-and-when-not-to-use)
8. [Spring Boot Implementation](#8-spring-boot-implementation)

---

## 1. Traditional CRUD vs Event Sourcing

**Real-World Analogy:** Think of a **Bank Passbook (Ledger)**. A bank never erases your previous balance and writes a new number on top. Every deposit and withdrawal is appended as a permanent line item, and your balance is the sum of those events.

| Dimension | Traditional CRUD | Event Sourcing |
|---|---|---|
| **Source of Truth** | Current state row (`UPDATE` in place) | Append-only **Event Store** (`INSERT` only) |
| **Audit Trail** | Needs separate audit logs/triggers | **Built-in 100% accurate audit history** |
| **Time Travel** | Impossible without backups | Replay events up to any `version` or `timestamp` |
| **Write Performance** | Row locks on `UPDATE` | Fast append-only `INSERT` |
| **Read Performance** | Direct `SELECT` | Needs **CQRS Read Projections** for fast queries |
| **Complexity** | Low | Medium–High (eventual consistency, versioning) |

---

## 2. Core Building Blocks

```
Command (Withdraw $200)
   │
   ▼
┌──────────────────────────────────────────────────────────┐
│ 1. Rehydrate Aggregate (Load Snapshot + New Events)      │
│ 2. Validate Business Rules (balance >= 200?)             │
│ 3. Emit Domain Event: MoneyWithdrawnEvent(amount=200)    │
└──────────────────────────┬───────────────────────────────┘
                           │ Atomic Append (version = N + 1)
                           ▼
┌──────────────────────────────────────────────────────────┐
│               EVENT STORE (Append-Only DB)               │
│  v1: AccountCreated ($0)                                 │
│  v2: MoneyDeposited ($1000)                              │
│  v3: MoneyWithdrawn ($200)  ◄── Newly appended           │
└──────────────────────────┬───────────────────────────────┘
                           │ Publish / Project
                           ▼
┌──────────────────────────────────────────────────────────┐
│          CQRS READ MODEL (account_summary_view)          │
│          account_id: A1 | balance: $800 | version: 3     │
└──────────────────────────────────────────────────────────┘
```

1. **Command:** An intent to change state (*"Withdraw $200"* — can be rejected).
2. **Domain Event:** A fact that already happened (*"MoneyWithdrawn $200"* — **immutable**, past tense, never rejected).
3. **Aggregate:** The domain entity (`BankAccountAggregate`) that validates commands and applies events (`apply(event)`).
4. **Event Store:** Append-only persistence layer holding all events ordered by `(aggregate_id, version)`.
5. **Projections (Read Models):** Denormalized views updated as events arrive (e.g., PostgreSQL view, Redis, Elasticsearch).

---

## 3. Event Store Schema & Optimistic Concurrency

How do we prevent two concurrent requests from withdrawing money at the exact same time (**Double-Spend Race Condition**)?

**Answer: Optimistic Concurrency Control (OCC)** using a `UNIQUE (aggregate_id, version)` constraint in the Event Store!

```sql
CREATE TABLE event_store (
    event_id       VARCHAR(36) PRIMARY KEY,
    aggregate_id   VARCHAR(64) NOT NULL,
    aggregate_type VARCHAR(64) NOT NULL,
    version        BIGINT NOT NULL,
    event_type     VARCHAR(100) NOT NULL,
    payload        TEXT NOT NULL,          -- JSON serialized event
    occurred_at    TIMESTAMP NOT NULL,
    CONSTRAINT uq_aggregate_version UNIQUE (aggregate_id, version)
);
```

### How OCC Works Under Concurrency:
- Thread A and Thread B both load Account `A1` at `version = 2` (balance = `$500`).
- Thread A tries to append `MoneyWithdrawn($400)` with `version = 3` → **Succeeds!**
- Thread B tries to append `MoneyWithdrawn($400)` with `version = 3` → **Fails with `UniqueConstraintViolationException`!** Thread B reloads `version = 3` (balance = `$100`), sees insufficient funds, and cleanly rejects the withdrawal.

---

## 4. Aggregate Rehydration & Snapshots

### The Replay Bottleneck
If an active bank account has **500,000 events** over 10 years, loading all 500,000 rows on every command is too slow.

### Solution: Periodic Snapshots
Every $K$ events (e.g. every `50` events, or `5` in our demo), save a serialized snapshot of the aggregate state at `version = K`:

```sql
CREATE TABLE aggregate_snapshots (
    aggregate_id   VARCHAR(64) PRIMARY KEY,
    version        BIGINT NOT NULL,
    state_payload  TEXT NOT NULL,
    updated_at     TIMESTAMP NOT NULL
);
```

**Fast Rehydration Algorithm:**
1. Load latest snapshot for `aggregate_id` (say `version = 500`, `balance = $12,400`).
2. Query **only events where `version > 500`** (`SELECT * FROM event_store WHERE aggregate_id = ? AND version > 500 ORDER BY version ASC`).
3. Apply those few remaining events → Aggregate is ready in $< 2\text{ms}$!

---

## 5. Event Sourcing + CQRS Projection Pipeline

Event Sourcing almost always pairs with **CQRS (Command Query Responsibility Segregation)**:
- **Write Side:** Validates commands → appends events to `event_store` (zero `JOIN`s, pure append).
- **Read Side:** Listens to events and updates optimized query tables (e.g. `account_summary_view` for instant `GET /accounts/{id}` or `GET /accounts?minBalance=1000`).

---

## 6. Time-Travel Debugging & Schema Evolution (Upcasting)

- **Time Travel:** Want to know the exact account balance right before a bug happened at `version = 42`? Just replay events `1..42`!
- **Schema Evolution (Upcasting):** Because stored events are **immutable**, never run `UPDATE` on old JSON payloads when a field is added/renamed. Instead, write an **Upcaster** in code that transforms `EventV1` JSON → `EventV2` object on read.

---

## 7. When to Use (and When NOT to Use)

| Use Event Sourcing When... | Avoid Event Sourcing When... |
|---|---|
| Financial ledgers, banking, payments, wallets | Simple CRUD admin panels / blogs |
| Strict compliance & audit trails (healthcare, legal) | Team is unfamiliar with eventual consistency |
| Complex workflows needing time-travel / replay | Queries require ad-hoc joins without projections |

---

## 8. Spring Boot Implementation

A complete, runnable **Spring Boot 3 + JPA + H2** Event Sourcing project is available here:
👉 [`code/event_sourcing/spring_boot_event_sourcing/`](../../code/event_sourcing/spring_boot_event_sourcing/)

It implements:
- Append-only `EventStore` with **Optimistic Concurrency Control** (`UNIQUE (aggregate_id, version)`)
- **Aggregate Rehydration** (`BankAccountAggregate`)
- **Automatic Snapshotting** every 5 events
- **CQRS Read Model Projection** (`AccountSummaryEntity`)
- **Time-Travel API** (`GET /api/accounts/{id}/history?atVersion=3`)
- **Full Audit Log API** (`GET /api/accounts/{id}/events`)
