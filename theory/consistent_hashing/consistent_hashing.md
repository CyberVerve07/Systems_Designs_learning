# 🔄 Day 13: Consistent Hashing & Virtual Nodes

> **Why It Matters in Production:** Traditional `hash(key) % N` breaks catastrophically when a cache or database node is added or removed — up to **~80–90% of all keys** remap, causing a massive **Cache Stampede** against your database. **Consistent Hashing** bounds key movement to just $K / N$!

---

## 📌 Table of Contents
1. [The Problem with Modulo Hashing (`hash(key) % N`)](#1-the-problem-with-modulo-hashing-hashkey--n)
2. [How Consistent Hashing Works (The Hash Ring)](#2-how-consistent-hashing-works-the-hash-ring)
3. [The Skew Problem & Virtual Nodes (vNodes)](#3-the-skew-problem--virtual-nodes-vnodes)
4. [Real-World Production Uses](#4-real-world-production-uses)
5. [Working Java Implementation](#5-working-java-implementation)

---

## 1. The Problem with Modulo Hashing (`hash(key) % N`)

Suppose you have 4 Redis nodes (`N = 4`):
- `key = "user:10"` → `hash % 4 = 2` (Node 2)
- `key = "user:11"` → `hash % 4 = 3` (Node 3)

Now **Node 3 crashes** (`N` becomes `3`):
- Every key's formula changes from `% 4` to `% 3`.
- Almost **all keys** map to different nodes → near-100% cache miss rate → database melts down!

---

## 2. How Consistent Hashing Works (The Hash Ring)

We map both **Servers** and **Keys** onto a circular hash space $[0, 2^{32}-1]$ (or $[0, 2^{64}-1]$):

```mermaid
graph LR
    subgraph "Consistent Hash Ring (0 to 2^32 - 1)"
        N0["Node A (pos: 100)"] -->|clockwise| K1["Key 'order:42' (pos: 180) -> lands on Node B"]
        K1 --> N1["Node B (pos: 500)"]
        N1 --> K2["Key 'user:7' (pos: 720) -> lands on Node C"]
        K2 --> N2["Node C (pos: 900)"]
        N2 -->|wraps around| N0
    end
```

### Routing Rule:
1. Hash each server ID (e.g. `MD5("node-A")`) to place it on the ring.
2. Hash each key (`MD5("order:42")`), then walk **clockwise** until you hit the **first server** (`ceilingEntry` in a `TreeMap`).
3. If **Node B fails**, *only* keys between `Node A` and `Node B` move to `Node C`. Keys on `Node A` and `Node C` stay untouched!

---

## 3. The Skew Problem & Virtual Nodes (vNodes)

With only 3 physical servers on a $2^{32}$ ring, random hashes can cluster together — leaving Node A with **70% of traffic** and Node B with **10%**.

**Solution: Virtual Nodes (vNodes)**
Each physical server gets **$V$ virtual positions** on the ring (e.g., `V = 150` vNodes: `"node-A#0"`, `"node-A#1"`, ..., `"node-A#149"`):

| Metric | Without vNodes ($V=1$) | With vNodes ($V=150$) |
|---|---|---|
| **Load Distribution** | Highly skewed (up to 3x imbalance) | Uniform (~$\pm 5\%$ variance) |
| **On Node Failure** | 1 neighbor absorbs 100% of dead node's load | Load spreads evenly across **all** surviving nodes |
| **Heterogeneous Hardware** | Not supported | Big server gets 300 vNodes, small gets 100 vNodes |

---

## 4. Real-World Production Uses
- **Amazon DynamoDB & Apache Cassandra:** Partitioning data across storage nodes.
- **Akamai / Cloudflare CDN:** Routing URLs to edge cache servers.
- **Envoy / NGINX Load Balancers:** Sticky session routing without central state.
- **Discord / Chat Systems:** Routing WebSocket room state to stateful gateway pods.

---

## 5. Working Java Implementation

See [`code/consistent_hashing/consistent_hashing_example/`](../../code/consistent_hashing/consistent_hashing_example/) for a complete Java 17 implementation using `TreeMap` + `MessageDigest` (MD5), demonstrating **key redistribution %** when a node is added or removed.
