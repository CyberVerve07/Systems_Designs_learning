# ⚡ Redis System Design Deep Dive: Internals, 16,384 Hash Slots, Data Structures, Patterns & Spring Boot

> A complete production-grade guide to **how Redis works under the hood**: Single-threaded Event Loop, **why 16,384 hash slots**, internal data structure encodings, all caching & eviction patterns, **Thundering Herd** mitigation, and **Spring Boot (`spring-boot-starter-data-redis`)** implementation.

---

## 📌 Table of Contents
1. [How Redis Works Internally (The Event Loop)](#1-how-redis-works-internally-the-event-loop)
2. [Why 16,384 Hash Slots in Redis Cluster?](#2-why-16384-hash-slots-in-redis-cluster)
3. [Redis Data Structures & Internal Encodings](#3-redis-data-structures--internal-encodings)
4. [All Caching Patterns](#4-all-caching-patterns)
5. [Eviction Policies & Expiration Mechanics](#5-eviction-policies--expiration-mechanics)
6. [Cache Failure Modes & Thundering Herd Mitigation](#6-cache-failure-modes--thundering-herd-mitigation)
7. [Persistence & High Availability (RDB, AOF, Sentinel, Cluster)](#7-persistence--high-availability-rdb-aof-sentinel-cluster)
8. [Spring Boot Implementation](#8-spring-boot-implementation)

---

## 1. How Redis Works Internally (The Event Loop)

People often ask: *"How can Redis handle 100,000+ ops/sec on a single thread while multi-threaded databases struggle?"*

### 1.1 I/O Multiplexing + Single-Threaded Event Loop

Redis uses **I/O Multiplexing** (`epoll` on Linux, `kqueue` on macOS/BSD) inside an **Event Loop (`aeEventLoop`)**. A single thread monitors thousands of concurrent client sockets without blocking on any one socket.

```
Clients (10,000+ TCP Connections)
   │      │      │      │
   ▼      ▼      ▼      ▼
┌──────────────────────────────────────────────────────────┐
│            OS Kernel: epoll / kqueue                     │
│  (Watches all sockets, notifies only READY sockets)      │
└──────────────────────────┬───────────────────────────────┘
                           │ Ready Socket Events
                           ▼
┌──────────────────────────────────────────────────────────┐
│         Redis Single-Threaded Event Loop                 │
│  1. Read & Parse RESP command                            │
│  2. Execute in RAM (~100 nanoseconds, NO locks!)         │
│  3. Push reply to client output buffer                   │
└──────────────────────────────────────────────────────────┘
```

### 1.2 Why Single-Threaded Execution is So Fast
1. **In-Memory (RAM) Execution:** RAM access is ~100ns vs SSD (~100µs) vs Network (~1ms). CPU is rarely the bottleneck — **network and memory bandwidth** are.
2. **Zero Lock / Mutex Contention:** No thread-safety locks needed on internal hash tables or skip lists.
3. **Zero Context Switching:** OS doesn't waste CPU cycles swapping thread stacks or invalidating CPU L1/L2 caches.
4. **Atomic by Default:** Every command (and Lua script) executes atomically without interleaving.

### 1.3 Redis 6.0+ Threaded I/O (Best of Both Worlds)
Since Redis 6.0, **network socket reading and writing** (parsing RESP & flushing responses) can be offloaded to multiple **I/O threads**, while **command execution remains strictly single-threaded**:
- Network I/O bottlenecks? Solved by I/O threads.
- Thread-safety & atomicity? Preserved by single-threaded execution!

> **Golden Rule:** Because command execution is single-threaded, **never run $O(N)$ blocking commands** like `KEYS *`, `FLUSHALL` (without `ASYNC`), or huge `SMEMBERS` in production — a 2-second command stalls *every* client! Use `SCAN`, `SSCAN`, `HSCAN`, `UNLINK` instead.

---

## 2. Why 16,384 Hash Slots in Redis Cluster?

In **Redis Cluster**, data is partitioned across master nodes using **16,384 hash slots** (`0` to `16383`), **NOT** Consistent Hashing directly on node IPs:

$$\text{Hash Slot} = \text{CRC16}(\text{key}) \bmod 16384$$

### Why `16,384` ($2^{14}$) and NOT `65,536` ($2^{16}$)?

`CRC16` produces a 16-bit output (`0` to `65,535`). Yet Redis creator Salvatore Sanfilippo (antirez) deliberately chose **16,384**:

| Reason | Explanation |
|---|---|
| **1. Heartbeat Packet Size** | Every node in Redis Cluster sends periodic **gossip/heartbeat** packets to other nodes containing a **bitmap** of which slots it owns. <br>• `16,384 bits = 2 KB` per heartbeat <br>• `65,536 bits = 8 KB` per heartbeat <br>At 100+ nodes pinging each other every second, 8 KB packets waste serious network bandwidth. |
| **2. Max Cluster Size** | Redis Cluster is designed to scale up to **~1,000 master nodes**. With 16,384 slots, even a 1,000-node cluster has ~16 slots per node — plenty of granularity for resharding. |
| **3. Bitmap Compression** | When a node owns a subset of slots, a 2 KB bitmap compresses far more efficiently in gossip headers than an 8 KB sparse bitmap. |

### Multi-Key Operations & Hash Tags (`{...}`)
In Redis Cluster, `MGET key1 key2` fails with `CROSSSLOT` if `key1` and `key2` map to different slots.  
**Solution — Hash Tags:** If a key contains `{...}`, Redis hashes **only the substring inside `{}`**:
```text
{user:42}:profile   ──▶ CRC16("user:42") % 16384 = Slot 5912
{user:42}:orders    ──▶ CRC16("user:42") % 16384 = Slot 5912  (Same node!)
```

---

## 3. Redis Data Structures & Internal Encodings

Redis optimizes memory by choosing compact **internal encodings** for small objects and switching to high-speed structures as they grow:

| Data Type | Internal Encodings | Time Complexity (Common Ops) | Production Use Cases |
|---|---|---|---|
| **String** | `int`, `embstr` (≤44B), `raw` (SDS) | `GET`/`SET`/`INCR`: $O(1)$ | Cache JSON, Distributed Locks, Counters, Rate Limits |
| **Hash** | `listpack` (small), `hashtable` (large) | `HGET`/`HSET`: $O(1)$ | User Profiles, Shopping Carts, Object fields |
| **List** | `quicklist` (linked list of `listpack`s) | `LPUSH`/`RPOP`: $O(1)$, `LRANGE`: $O(S+N)$ | Activity Feeds, Bounded Logs, Simple Queues |
| **Set** | `intset`, `listpack`, `hashtable` | `SADD`/`SISMEMBER`: $O(1)$ | Unique Visitors, Tags, Mutual Friends (`SINTER`) |
| **Sorted Set (ZSET)** | `listpack` (small), **Skip List + Hash Table** | `ZADD`/`ZRANGE`: $O(\log N)$, `ZSCORE`: $O(1)$ | Leaderboards, Sliding Window Rate Limiter, Delayed Queues |
| **Bitmap** | String (bit array) | `SETBIT`/`BITCOUNT`: $O(1)$ / $O(N)$ | Daily Active Users (500M users = ~62 MB!) |
| **HyperLogLog** | Sparse / Dense 12 KB register | `PFADD`/`PFCOUNT`: $O(1)$ | Unique page views with 0.81% error in **12 KB fixed RAM** |
| **Geospatial** | ZSET (52-bit Geohash score) | `GEOADD`/`GEOSEARCH`: $O(\log N)$ | Nearby drivers (Uber), Nearby restaurants |
| **Streams** | Radix Tree + `listpack` | `XADD`/`XREADGROUP`: $O(1)$ | Kafka-style Event Bus with Consumer Groups & ACKs |

> **Why ZSET uses BOTH a Skip List and a Hash Table:**  
> - **Hash Table** gives $O(1)$ lookup for `ZSCORE leaderboard "user_42"`.  
> - **Skip List** keeps elements sorted by score for $O(\log N)$ range queries like `ZREVRANGE leaderboard 0 9` (Top 10).

---

## 4. All Caching Patterns

### 4.1 Cache-Aside (Lazy Loading) — *Most Common*
Application code manages both Cache and DB:
1. **Read:** Check Redis → Hit? Return. Miss? Read DB → Write to Redis (with TTL) → Return.
2. **Write:** Update DB → **Delete (Invalidate)** cache key (better than updating cache to avoid race conditions!).

```
App ──1. GET key──▶ Redis (MISS)
App ──2. SELECT───▶ Database
App ──3. SETEX────▶ Redis
```
- **Pros:** Only requested data is cached; resilient if Redis is down (falls back to DB).
- **Cons:** First request is a cache miss (higher latency); risk of brief stale data.

### 4.2 Read-Through
Cache sits *in front* of the DB. The app only talks to the Cache provider; on a miss, the **cache layer itself** loads from DB and populates itself.
- **Pros:** Clean application code.
- **Cons:** Requires a cache provider/plugin that understands your DB schema (e.g., Hazelcast, NCache, or Spring `@Cacheable` abstraction).

### 4.3 Write-Through
Every write goes to **Cache + DB synchronously** before returning `200 OK`:
- **Pros:** Cache is always consistent with DB; zero stale reads.
- **Cons:** Higher write latency (2 hops); caches data that might never be read (mitigate with TTL).

### 4.4 Write-Behind (Write-Back)
App writes **only to Redis** (returns `200 OK` in <1ms). A background worker batches and flushes dirty keys to the DB asynchronously:
- **Pros:** Blazing fast write throughput; coalesces 1,000 increments into 1 DB `UPDATE` (ideal for **Likes / View Counters**).
- **Cons:** Risk of data loss if Redis crashes before flushing (mitigate with AOF + Replication).

### 4.5 Refresh-Ahead
Before a hot key's TTL expires, the cache **asynchronously refreshes** it in the background so users never experience a cache miss latency spike.

---

## 5. Eviction Policies & Expiration Mechanics

When Redis hits `maxmemory`, it uses one of **8 eviction policies**:

| Policy | Scope | Algorithm | When to Use |
|---|---|---|---|
| `noeviction` *(default)* | — | Returns error on writes | Redis used as primary store / locks / queues (never drop data!) |
| `allkeys-lru` | All keys | Least Recently Used | General-purpose pure cache |
| `volatile-lru` | Keys with TTL only | Least Recently Used | Mix of persistent keys + cache keys |
| **`allkeys-lfu`** | All keys | **Least Frequently Used** | **Best for skewed/hot-key traffic** (keeps viral keys hot) |
| `volatile-lfu` | Keys with TTL only | Least Frequently Used | Mix of persistent + frequency-based cache |
| `allkeys-random` | All keys | Random | Uniform access distribution |
| `volatile-random` | Keys with TTL only | Random | Uniform access on TTL keys |
| `volatile-ttl` | Keys with TTL only | Shortest remaining TTL | Short-lived session/OTP caches |

### How Redis Evicts Without High Memory Overhead (Approximated LRU/LFU)
True LRU requires a global doubly-linked list across all keys (expensive memory pointers). Instead, Redis stores a **24-bit clock/counter** in each object header and samples `maxmemory-samples` (default **5** random keys), evicting the oldest/least-frequent among those 5!

### How TTL Expiration Works
1. **Passive (Lazy) Expiration:** When a client accesses a key, Redis checks if `now > expire_time`. If expired, delete it and return `nil`.
2. **Active Expiration:** A background loop runs **10 times per second**, picks 20 random keys with TTL, deletes expired ones, and repeats if >25% were expired.

---

## 6. Cache Failure Modes & Thundering Herd Mitigation

```
┌───────────────────────────────────────────────────────────────────────────┐
│                    THE 4 CLASSIC CACHE FAILURE MODES                      │
├───────────────────────────────────────────────────────────────────────────┤
│ 1. THUNDERING HERD (Cache Stampede)                                       │
│    A hot key (e.g. celebrity profile) expires at t=0.                     │
│    10,000 concurrent requests all see a CACHE MISS and hit the DB at once!│
│    ► Fix: Distributed Mutex (SETNX), Singleflight, Logical TTL Refresh    │
├───────────────────────────────────────────────────────────────────────────┤
│ 2. CACHE PENETRATION                                                      │
│    Attackers query non-existent IDs (id = -999).                          │
│    Not in Redis, not in DB -> nothing gets cached -> 100% traffic hits DB!│
│    ► Fix: Cache NULL values (short TTL 60s) + Bloom Filter before Redis   │
├───────────────────────────────────────────────────────────────────────────┤
│ 3. CACHE AVALANCHE                                                        │
│    100,000 keys loaded at startup all share TTL = 3600s -> expire together!│
│    ► Fix: TTL Jitter (3600s + rand(0, 300s)) + Multi-level Cache          │
├───────────────────────────────────────────────────────────────────────────┤
│ 4. HOT KEY PROBLEM                                                        │
│    One key gets 500k QPS -> saturates the single Redis shard owning it.    │
│    ► Fix: Local L1 Cache (Caffeine in Spring Boot) + Key Salting          │
└───────────────────────────────────────────────────────────────────────────┘
```

### Deep Dive: Solving Thundering Herd (3 Production Techniques)
1. **Distributed Mutex Lock (`SETNX` + TTL):**
   Only **1 thread** acquires `SET lock:product:42 uuid NX EX 5`, queries DB, populates Redis, and releases the lock. Other threads wait 20–50ms and retry reading Redis.
2. **In-Process Request Coalescing (`Singleflight`):**
   If 500 requests for `product:42` arrive on the same JVM pod simultaneously, only **1 DB call** is fired; all 500 threads share the same `CompletableFuture` result.
3. **Logical Expiration (Never Physically Expire Hot Keys):**
   Store `{ "data": ..., "logicalExpireAt": 1700000000 }` with **no Redis TTL**. When a thread sees `now > logicalExpireAt`, it returns the **slightly stale data immediately** and spawns 1 async background thread (guarded by `SETNX`) to refresh the cache. **Zero user-facing latency spikes!**

---

## 7. Persistence & High Availability (RDB, AOF, Sentinel, Cluster)

| Mechanism | How It Works | Pros | Cons |
|---|---|---|---|
| **RDB (Snapshot)** | `fork()` child process writes point-in-time binary snapshot (`dump.rdb`) via Copy-on-Write | Fast restarts, compact backups | Can lose last few minutes of data between snapshots |
| **AOF (Append-Only File)** | Logs every write command (`appendfsync everysec` loses at most 1s) | High durability | Larger files, slower replay on restart |
| **Hybrid (RDB + AOF)** | Default in Redis 4+: RDB preamble + AOF tail since last snapshot | Fast restart + <1s data loss | Slightly more disk I/O |

- **Redis Sentinel:** Master-Replica failover + monitoring (single-shard scale).
- **Redis Cluster:** Horizontal sharding across **16,384 slots** + automatic failover per shard.

---

## 8. Spring Boot Implementation

A complete, runnable **Spring Boot 3 + Spring Data Redis** module is included in:
👉 [`code/caching/spring_boot_redis_example/`](../../code/caching/spring_boot_redis_example/)

It demonstrates:
1. **`RedisTemplate<String, Object>`** with Jackson JSON serialization (no ugly Java binary serialization!).
2. **Cache-Aside + Cache Penetration protection** (caching null/missing markers with short TTL).
3. **Thundering Herd protection** using **Redis Distributed Mutex Lock (`setIfAbsent`)** + retry backoff.
4. **TTL Jitter** to prevent Cache Avalanche.
5. **Redis ZSET Leaderboard** (`ZADD` / `ZREVRANGE`) & **Atomic Counter (`INCRBY`)**.
6. **Spring Cache Annotations (`@Cacheable`, `@CacheEvict`)** with custom per-cache TTLs via `RedisCacheManager`.
