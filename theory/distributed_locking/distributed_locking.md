# 🔐 Day 14: Distributed Locking, Fencing Tokens & Consensus

> **Why Naive Locks Fail in Production:** A simple `SET lock:order:123 uuid NX EX 10` in Redis is **NOT** enough for financial or inventory correctness. If a JVM experiences a **15-second Stop-the-World GC pause**, its lock expires while it *thinks* it still holds the lock — causing **two workers to overwrite the same resource simultaneously**!

---

## 📌 Table of Contents
1. [The GC Pause Split-Brain Problem](#1-the-gc-pause-split-brain-problem)
2. [The Solution: Monotonic Fencing Tokens](#2-the-solution-monotonic-fencing-tokens)
3. [Redis Single-Node Lock vs Redlock vs ZooKeeper/etcd](#3-redis-single-node-lock-vs-redlock-vs-zookeeperetcd)
4. [Working Java Implementation](#4-working-java-implementation)

---

## 1. The GC Pause Split-Brain Problem

```mermaid
sequenceDiagram
    autonumber
    participant C1 as Client 1 (Worker A)
    participant Lock as Lock Service (Redis/etcd)
    participant C2 as Client 2 (Worker B)
    participant DB as Storage / DB

    C1->>Lock: Acquire Lock (TTL = 10s)
    Lock-->>C1: OK (Lease granted)
    Note over C1: Stop-the-World GC Pause (15s)!
    Note over Lock: Lock TTL expires at t=10s!
    C2->>Lock: Acquire Lock (TTL = 10s)
    Lock-->>C2: OK (Lease granted to C2)
    C2->>DB: Write Data (Valid)
    Note over C1: GC finishes! C1 still thinks it holds the lock!
    C1->>DB: Write Data (CORRUPTS C2's write!)
```

---

## 2. The Solution: Monotonic Fencing Tokens

Every time the Lock Service grants a lock, it issues a **strictly increasing (monotonic) Fencing Token** (e.g., `token = 33`, then `34`):

```mermaid
sequenceDiagram
    autonumber
    participant C1 as Client 1
    participant Lock as Fenced Lock Service
    participant C2 as Client 2
    participant DB as Storage Node (Checks Token)

    C1->>Lock: Acquire Lock
    Lock-->>C1: Granted (fencingToken = 33)
    Note over C1: GC Pause! Lease expires.
    C2->>Lock: Acquire Lock
    Lock-->>C2: Granted (fencingToken = 34)
    C2->>DB: Write(data, token = 34)
    DB-->>C2: Accepted (lastToken = 34)
    C1->>DB: Write(data, token = 33)
    DB-->>C1: REJECTED! (33 < lastToken 34)
```

> **Key Insight:** The Lock Service alone cannot stop a paused client from sending a stale request — **the Storage/DB layer MUST validate `incomingToken > lastAcceptedToken`**!

---

## 3. Redis Single-Node Lock vs Redlock vs ZooKeeper/etcd

| Mechanism | Consensus | Fencing Token? | Best For |
|---|---|---|---|
| **Single Redis (`SET NX EX` + Lua unlock)** | None (async replication can lose lock on failover) | ❌ Not built-in (needs `INCR` token) | Efficiency locks (preventing duplicate cron/cache rebuilds) |
| **Redlock (5 independent Redis masters)** | Majority quorum ($N/2 + 1$) | ⚠️ Clock-dependent (criticized by Martin Kleppmann) | Best-effort distributed locks without ZooKeeper |
| **etcd / ZooKeeper / Consul** | **Raft / Zab Consensus** | ✅ Built-in (`zxid` / `revision`) | **Strict correctness** (Leader Election, Distributed Payments, Inventory) |

---

## 4. Working Java Implementation

See [`code/distributed_locking/distributed_lock_example/`](../../code/distributed_locking/distributed_lock_example/) for a working Java 17 simulation of:
- `FencedLockManager`: Issues time-bounded leases with monotonic `AtomicLong` fencing tokens.
- `StorageNode`: Rejects stale writes whose `fencingToken <= lastSeenToken`.
- `DistributedLockDemo`: Simulates a GC pause on Worker-1 and proves Worker-2's write is protected!
