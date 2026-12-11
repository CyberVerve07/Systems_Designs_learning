# 🗄️ Database Low-Level Design (LLD): Story-Mode Schema Patterns, Relationships & High-Scale Counters

> **Domain Walkthrough ("PulseChat"):** An **SMS / Messaging + 24-Hour Stories + Social Engagement** app.  
> We will design the database from **100 users to 10M+ users**, covering every table relationship, production schema pattern, and how **counters (likes, story views, unread SMS)** are safely incremented at scale.

---

## 📌 Table of Contents
1. [Story Mode: Building "PulseChat" from Scratch](#1-story-mode-building-pulsechat-from-scratch)
2. [Core Table Relationships (Detailed LLD)](#2-core-table-relationships-detailed-lld)
   - [One-to-One (1:1) — Users & Profiles / Settings](#21-one-to-one-11--users--profiles--settings)
   - [One-to-Many (1:N) — Users, 24h Stories & SMS Messages](#22-one-to-many-1n--users-24h-stories--sms-messages)
   - [Many-to-Many (M:N) — Group Chats, Followers & Story Views](#23-many-to-many-mn--group-chats-followers--story-views)
   - [Self-Referencing (1:N) — Nested Comment Replies](#24-self-referencing-1n--nested-comment-replies)
   - [Polymorphic Associations — Likes on Stories, Comments & SMS](#25-polymorphic-associations--likes-on-stories-comments--sms)
3. [Production Schema Patterns](#3-production-schema-patterns)
   - [Primary Keys: Auto-Increment vs UUIDv4 vs UUIDv7/Snowflake](#31-primary-keys-auto-increment-vs-uuidv4-vs-uuidv7snowflake)
   - [Ephemeral Data Pattern (24h Stories & SMS OTPs)](#32-ephemeral-data-pattern-24h-stories--sms-otps)
   - [Soft Deletes & Partial Unique Indexes](#33-soft-deletes--partial-unique-indexes)
   - [Composite & Covering Indexes (Leftmost Prefix Rule)](#34-composite--covering-indexes-leftmost-prefix-rule)
4. [The Counter Increasing Part (Deep Dive)](#4-the-counter-increasing-part-deep-dive)
   - [Level 1: The Lost Update Bug (Read-Modify-Write)](#41-level-1-the-lost-update-bug-read-modify-write)
   - [Level 2: Atomic SQL Increment & Row-Lock Contention](#42-level-2-atomic-sql-increment--row-lock-contention)
   - [Level 3: Pessimistic vs Optimistic Locking](#43-level-3-pessimistic-vs-optimistic-locking)
   - [Level 4: Idempotent Increments (Preventing Double Likes)](#44-level-4-idempotent-increments-preventing-double-likes)
   - [Level 5: SQL Sharded Counters (Solving the Celebrity Hotspot)](#45-level-5-sql-sharded-counters-solving-the-celebrity-hotspot)
   - [Level 6: Write-Behind Batching (Redis + Periodic DB Flush)](#46-level-6-write-behind-batching-redis--periodic-db-flush)
5. [Complete ER Diagram (PulseChat)](#5-complete-er-diagram-pulsechat)
6. [Quick LLD Cheat Sheet](#6-quick-lld-cheat-sheet)

---

## 1. Story Mode: Building "PulseChat" from Scratch

Imagine you are the backend engineer for **PulseChat** — a platform combining:
- **SMS / Direct Messaging** (1-on-1 & Group Chats, OTPs, Unread counts)
- **24-Hour Stories** (like Instagram Stories / WhatsApp Status with view counts & likes)
- **Comments & Reactions** (likes on stories, replies on comments, reactions on SMS)

Let's watch how the database schema evolves as real-world product requirements arrive:

| Chapter | Product Requirement | DB Design Concept Unlocked |
|---|---|---|
| **Ch. 1** | "Users log in with phone/email, plus have a bio, avatar, and privacy settings." | **1:1 Relationship** & Vertical Partitioning |
| **Ch. 2** | "Users post 24h Stories and send SMS/Chat messages." | **1:N Relationship**, Foreign Keys & Ephemeral TTL Partitioning |
| **Ch. 3** | "Users join Group Chats, follow creators, and view others' stories." | **M:N Relationship** & Junction Tables with Composite Keys |
| **Ch. 4** | "Users reply to comments on stories." | **Self-Referencing Relationship** (Adjacency List) |
| **Ch. 5** | "Users can ❤️ Like a Story, a Comment, OR an SMS message." | **Polymorphic Association** Patterns |
| **Ch. 6** | "A celebrity posts a Story — 50,000 people view & like it per second!" | **Counter Contention**, Idempotency, Sharded Counters & Write-Behind |

---

## 2. Core Table Relationships (Detailed LLD)

### 2.1 One-to-One (1:1) — `users` ↔ `user_profiles` & `user_settings`

**Story:** On Day 1, you put everything in one `users` table (40 columns: `phone`, `password_hash`, `bio`, `avatar_url`, `dark_mode`, `sms_opt_in`, `last_login_ip`...).  
**Problem:** Every time someone loads a chat list, the DB reads wide rows full of `bio` and `settings` JSON, polluting the buffer pool cache. Also, auth fields (`password_hash`) have strict security access rules.

**Solution:** Split into **1:1** tables using **Vertical Partitioning**.

```sql
-- Hot, compact table used by Auth & every API request
CREATE TABLE users (
    id            BIGINT PRIMARY KEY,          -- Snowflake / TSID
    phone_number  VARCHAR(20) NOT NULL UNIQUE,
    username      VARCHAR(30) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    status        VARCHAR(20) DEFAULT 'ACTIVE',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 1:1 via Shared Primary Key (user_id is BOTH PK and FK)
CREATE TABLE user_profiles (
    user_id       BIGINT PRIMARY KEY,
    display_name  VARCHAR(100),
    bio           TEXT,
    avatar_url    VARCHAR(500),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_profile_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

-- 1:1 via Unique Foreign Key (alternative style)
CREATE TABLE user_settings (
    id                  BIGINT PRIMARY KEY,
    user_id             BIGINT NOT NULL UNIQUE, -- UNIQUE enforces 1:1!
    sms_notifications   BOOLEAN NOT NULL DEFAULT TRUE,
    story_privacy       VARCHAR(20) NOT NULL DEFAULT 'FOLLOWERS',
    CONSTRAINT fk_settings_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);
```

> **LLD Rule of Thumb:** Without the `UNIQUE` constraint on `user_id` (or making `user_id` the `PRIMARY KEY`), the database actually allows **1:N**, not **1:1**!

---

### 2.2 One-to-Many (1:N) — Users, 24h Stories & SMS Messages

**Story:** One user can post **many** Stories (`stories`), and one Story belongs to **exactly one** User. Similarly, one chat room has **many** SMS/chat messages (`messages`).

**Rule:** The Foreign Key (`user_id`) **always** lives on the **"Many" side** (`stories`).

```sql
CREATE TABLE stories (
    id            BIGINT PRIMARY KEY,
    user_id       BIGINT NOT NULL,             -- FK on the "Many" side
    media_url     VARCHAR(500) NOT NULL,
    caption       VARCHAR(280),
    view_count    BIGINT NOT NULL DEFAULT 0,   -- Denormalized counter (see Section 4!)
    like_count    BIGINT NOT NULL DEFAULT 0,
    expires_at    TIMESTAMPTZ NOT NULL,        -- created_at + 24 hours
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_story_user
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

-- Index for: "Fetch active stories for a user, newest first"
CREATE INDEX idx_stories_user_active ON stories (user_id, expires_at DESC);
```

```sql
CREATE TABLE sms_messages (
    id             BIGINT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    sender_id      BIGINT NOT NULL,
    body           TEXT NOT NULL,
    delivery_state VARCHAR(20) NOT NULL DEFAULT 'SENT', -- SENT, DELIVERED, READ, FAILED
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_msg_sender FOREIGN KEY (sender_id) REFERENCES users(id)
);

-- Index for: "Load latest 50 messages in a conversation (cursor pagination)"
CREATE INDEX idx_messages_conv_id ON sms_messages (conversation_id, id DESC);
```

**`ON DELETE CASCADE` vs Soft Delete:**
- For **personal settings/profiles**, `ON DELETE CASCADE` is clean.
- For **financial/audit/SMS logs**, **never** `CASCADE` delete — use `ON DELETE RESTRICT` or Soft Delete (`deleted_at`), otherwise deleting one user wipes out the other person's chat history!

---

### 2.3 Many-to-Many (M:N) — Group Chats, Followers & Story Views

**Story:**
1. A User can join **many** Conversations/Group Chats, and a Conversation has **many** Users.
2. A User can view **many** Stories, and a Story is viewed by **many** Users.

Relational databases **cannot** represent M:N directly between two tables. You must introduce a **Junction (Bridge / Join) Table** that turns M:N into two 1:N relationships:
`users (1) ──< (N) conversation_members (N) >── (1) conversations`

```sql
CREATE TABLE conversations (
    id              BIGINT PRIMARY KEY,
    type            VARCHAR(20) NOT NULL, -- 'DIRECT' or 'GROUP'
    title           VARCHAR(100),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Junction Table with Composite Primary Key + Extra Attributes
CREATE TABLE conversation_members (
    conversation_id BIGINT NOT NULL,
    user_id         BIGINT NOT NULL,
    role            VARCHAR(20) NOT NULL DEFAULT 'MEMBER', -- 'ADMIN', 'MEMBER'
    unread_count    INT NOT NULL DEFAULT 0,                -- Per-user unread SMS counter!
    last_read_msg_id BIGINT,
    joined_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (conversation_id, user_id),                -- Prevents duplicate membership
    CONSTRAINT fk_cm_conv FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE,
    CONSTRAINT fk_cm_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

-- Reverse lookup index: "Get all conversations for User X"
CREATE INDEX idx_cm_user_conv ON conversation_members (user_id, conversation_id);
```

> **Why the reverse index `idx_cm_user_conv (user_id, conversation_id)`?**  
> Because `PRIMARY KEY (conversation_id, user_id)` can quickly answer *"Who is in Conversation C?"*, but **cannot** efficiently answer *"Which conversations is User U in?"* (due to the Leftmost Prefix Rule).

#### Self-Referencing M:N (Followers Graph)
```sql
CREATE TABLE user_follows (
    follower_id  BIGINT NOT NULL,
    followee_id  BIGINT NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (follower_id, followee_id),
    CHECK (follower_id <> followee_id), -- Prevent following yourself
    CONSTRAINT fk_follower FOREIGN KEY (follower_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_followee FOREIGN KEY (followee_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX idx_follows_followee ON user_follows (followee_id, follower_id);
```

---

### 2.4 Self-Referencing (1:N) — Nested Comment Replies

**Story:** Users comment on a Story, and other users reply to those comments. A comment can have a `parent_comment_id` pointing back to the **same** `story_comments` table.

```sql
CREATE TABLE story_comments (
    id                BIGINT PRIMARY KEY,
    story_id          BIGINT NOT NULL,
    user_id           BIGINT NOT NULL,
    parent_comment_id BIGINT NULL,             -- NULL = top-level comment, NOT NULL = reply
    content           TEXT NOT NULL,
    like_count        BIGINT NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_sc_story  FOREIGN KEY (story_id) REFERENCES stories(id) ON DELETE CASCADE,
    CONSTRAINT fk_sc_user   FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_sc_parent FOREIGN KEY (parent_comment_id) REFERENCES story_comments(id) ON DELETE CASCADE
);

CREATE INDEX idx_sc_story_parent ON story_comments (story_id, parent_comment_id, id DESC);
```

> **LLD Tip (2-Level Cap):** In production (Instagram/YouTube), even if a user replies to a reply, the app stores `parent_comment_id = root_comment_id` and mentions `@username` in text. That way you fetch a thread in **1 flat query** without expensive `WITH RECURSIVE` SQL CTEs!

---

### 2.5 Polymorphic Associations — Likes on Stories, Comments & SMS

**Story:** Users can tap ❤️ / 👍 on a **Story**, a **Comment**, OR an **SMS Message**. How do you model `likes`?

There are **3 classic LLD patterns** — know the trade-offs of each:

#### Pattern A: Single `reactions` Table with `(target_type, target_id)`
```sql
CREATE TABLE reactions (
    id            BIGINT PRIMARY KEY,
    target_type   VARCHAR(20) NOT NULL, -- 'STORY', 'COMMENT', 'SMS_MESSAGE'
    target_id     BIGINT NOT NULL,
    user_id       BIGINT NOT NULL,
    reaction_type VARCHAR(20) NOT NULL DEFAULT 'LIKE',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (target_type, target_id, user_id) -- One reaction per user per item
);
```
- **Pros:** Simple, extensible (adding `REEL` needs zero DDL changes).
- **Cons:** **Cannot enforce Foreign Keys** on `target_id` (PostgreSQL/MySQL can't point one FK to 3 different tables). Orphaned rows are possible if not cleaned up by app/async jobs.

#### Pattern B: Exclusive Arcs (Nullable FKs + `CHECK` Constraint)
```sql
CREATE TABLE reactions_strict (
    id          BIGINT PRIMARY KEY,
    user_id     BIGINT NOT NULL,
    story_id    BIGINT NULL REFERENCES stories(id) ON DELETE CASCADE,
    comment_id  BIGINT NULL REFERENCES story_comments(id) ON DELETE CASCADE,
    message_id  BIGINT NULL REFERENCES sms_messages(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    -- Exactly ONE of the three must be non-null
    CHECK (
        (story_id IS NOT NULL)::INT +
        (comment_id IS NOT NULL)::INT +
        (message_id IS NOT NULL)::INT = 1
    )
);
```
- **Pros:** 100% referential integrity via real Foreign Keys + automatic `CASCADE` deletes.
- **Cons:** Adding a new target type requires `ALTER TABLE` + updating the `CHECK` constraint.

#### Pattern C: Separate Tables (`story_likes`, `comment_likes`, `message_reactions`)
- **Pros:** Best performance, clean FKs, easy independent sharding/archival.
- **Cons:** More tables and boilerplate code.
- **Verdict:** High-scale systems (Instagram, Twitter) prefer **Pattern C** or **Pattern A in NoSQL/Sharded SQL**; B2B/enterprise apps with strict integrity prefer **Pattern B**.

---

## 3. Production Schema Patterns

### 3.1 Primary Keys: Auto-Increment vs UUIDv4 vs UUIDv7/Snowflake

| Key Type | Size | B-Tree Insert Speed | Distributed Safe? | Verdict |
|---|---|---|---|---|
| `BIGSERIAL / AUTO_INCREMENT` | 8 bytes | ⚡ Fastest (sequential) | ❌ No (single DB bottleneck) | Good for single-DB monoliths |
| `UUIDv4` (Random) | 16 bytes | 🐢 Slow at scale (page splits, cache misses) | ✅ Yes | Avoid as clustered PK on large tables |
| **`UUIDv7` / Snowflake (TSID)** | 16 / 8 bytes | ⚡ Fast (time-ordered!) | ✅ Yes | **Gold standard for distributed LLD** |

> **Why does UUIDv4 hurt DB performance?**  
> Clustered B-Tree indexes (like MySQL InnoDB's Primary Key) store rows physically sorted by PK. Random UUIDv4 inserts jump to random disk pages, causing **page fragmentation** and **buffer pool thrashing**. Time-ordered **Snowflake / UUIDv7** always appends to the rightmost page!

---

### 3.2 Ephemeral Data Pattern (24h Stories & SMS OTPs)

**Story:** Stories expire after **24 hours**. SMS OTP codes expire after **5 minutes**.  
**Anti-Pattern:** Running a cron job `DELETE FROM stories WHERE expires_at < NOW();` every minute.  
At millions of rows, mass `DELETE` creates massive **WAL/Undo logs, table locks, and vacuum/fragmentation overhead**.

**Production Pattern: Time-Based Table Partitioning + `DROP PARTITION`**
```sql
CREATE TABLE stories_partitioned (
    id          BIGINT NOT NULL,
    user_id     BIGINT NOT NULL,
    media_url   VARCHAR(500) NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (id, created_at)
) PARTITION BY RANGE (created_at);

-- Daily partitions:
-- stories_2026_12_10, stories_2026_12_11, stories_2026_12_12 ...
```
- When `2026-12-10` stories are > 24h old, you simply run:
  ```sql
  DROP TABLE stories_2026_12_10; -- Instant O(1) metadata operation, zero locks!
  ```
- Queries always filter `WHERE created_at >= NOW() - INTERVAL '24 hours'` so the DB only scans today's & yesterday's partitions (**Partition Pruning**).

---

### 3.3 Soft Deletes & Partial Unique Indexes

**Story:** A user deletes their account (`deleted_at = NOW()`), then later re-registers with the same `phone_number`.  
**Trap:** If you have `UNIQUE (phone_number)`, re-registration **fails** because the soft-deleted row still holds that phone number!

**Solution (PostgreSQL Partial Unique Index):**
```sql
CREATE UNIQUE INDEX uq_users_active_phone
ON users (phone_number)
WHERE deleted_at IS NULL;
```
Now multiple soft-deleted historical rows can share a phone number, while **at most one active user** can own it.

---

### 3.4 Composite & Covering Indexes (Leftmost Prefix Rule)

If you have `INDEX idx_story (user_id, expires_at, id)`:
- `WHERE user_id = 5` → ✅ Uses index
- `WHERE user_id = 5 AND expires_at > NOW()` → ✅ Uses index
- `WHERE expires_at > NOW()` → ❌ **Cannot** use this index (skipped `user_id`!)

**Rule:** Put **equality (`=`) columns first**, **range (`>`, `<`, `BETWEEN`) columns next**, and **sort (`ORDER BY`) columns** aligned.  
Want **Index-Only Scans** (zero table heap lookup)? Include small read columns:
```sql
CREATE INDEX idx_cm_unread_covering
ON conversation_members (user_id) INCLUDE (conversation_id, unread_count);
```

---

## 4. The Counter Increasing Part (Deep Dive)

This is one of the most frequently tested topics in both **HLD & LLD interviews**:  
*How do you increment `like_count`, `view_count`, or `unread_count` accurately when thousands of users hit the same row concurrently?*

---

### 4.1 Level 1: The Lost Update Bug (Read-Modify-Write)

**NEVER write this in application code:**
```java
// ❌ BROKEN UNDER CONCURRENCY
long current = db.query("SELECT like_count FROM stories WHERE id = 101"); // reads 10
db.execute("UPDATE stories SET like_count = ? WHERE id = 101", current + 1); // writes 11
```

```
Time   Thread A (User 1)              Thread B (User 2)              DB Value
t1     SELECT like_count -> 10                                       10
t2                                    SELECT like_count -> 10        10
t3     UPDATE SET like_count = 11                                    11
t4                                    UPDATE SET like_count = 11     11  <-- LOST UPDATE! Should be 12!
```

---

### 4.2 Level 2: Atomic SQL Increment & Row-Lock Contention

**Fix for Lost Updates (Low/Medium Traffic):**
```sql
-- ✅ Atomic in-place increment
UPDATE stories
SET like_count = like_count + 1
WHERE id = 101;
```
**How it works:** The database acquires an **exclusive row lock (X-lock)** on row `id = 101`, reads the latest committed value, adds `1`, writes it, and releases the lock on `COMMIT`.

**Where it breaks (The Celebrity Hotspot):**
- Every `UPDATE` on row `101` must wait in a single-file queue for the row lock.
- If a viral Story gets **10,000 views/likes per second**, connections pile up waiting for the lock → connection pool exhaustion → entire DB stalls!

---

### 4.3 Level 3: Pessimistic vs Optimistic Locking

| Approach | SQL Mechanism | Best For | Why Not for Viral Likes? |
|---|---|---|---|
| **Pessimistic Locking** | `BEGIN; SELECT ... FOR UPDATE; UPDATE ...; COMMIT;` | Bank balances, Inventory stock (must never oversell) | Serializes all requests behind one lock → terrible throughput |
| **Optimistic Locking** | `UPDATE stories SET like_count = like_count + 1, version = version + 1 WHERE id = 101 AND version = 5;` | Low-contention edits (e.g., editing profile/settings) | Under high contention, 99% of threads fail `version = 5` and retry in a storm |

---

### 4.4 Level 4: Idempotent Increments (Preventing Double Likes)

**Story:** User taps ❤️ twice quickly (or mobile network retries the HTTP request).  
If you just run `UPDATE stories SET like_count = like_count + 1`, the count becomes `+2` for one user!

**LLD Solution: Transactional Insert-First Guard**
```sql
BEGIN;

-- Step 1: Attempt to record the user's unique reaction
INSERT INTO story_likes (story_id, user_id, created_at)
VALUES (101, 42, NOW())
ON CONFLICT (story_id, user_id) DO NOTHING
RETURNING story_id;

-- Step 2: ONLY increment counter if Step 1 actually inserted a row!
-- (In app code or CTE: if rows_affected == 1)
UPDATE stories
SET like_count = like_count + 1
WHERE id = 101;

COMMIT;
```
Or as a single atomic SQL CTE (PostgreSQL):
```sql
WITH inserted AS (
    INSERT INTO story_likes (story_id, user_id)
    VALUES (101, 42)
    ON CONFLICT (story_id, user_id) DO NOTHING
    RETURNING story_id
)
UPDATE stories
SET like_count = like_count + 1
FROM inserted
WHERE stories.id = inserted.story_id;
```
- **First tap:** `inserted` returns 1 row → `like_count` increments by `+1`.
- **Duplicate retry:** `inserted` returns 0 rows → `UPDATE` touches 0 rows → **100% Idempotent!**

---

### 4.5 Level 5: SQL Sharded Counters (Solving the Celebrity Hotspot)

When a single row in `stories` becomes a write bottleneck, **split the counter across $N$ shard rows** (e.g., $N = 20$):

```sql
CREATE TABLE story_counter_shards (
    story_id   BIGINT NOT NULL,
    shard_id   SMALLINT NOT NULL,          -- 0 to 19
    view_count BIGINT NOT NULL DEFAULT 0,
    like_count BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (story_id, shard_id)
);
```

```
story_id = 101
├── shard_id = 0  │ view_count = 5,120
├── shard_id = 1  │ view_count = 5,089
├── ...
└── shard_id = 19 │ view_count = 5,104
```

- **On Write (View / Like):**
  Pick a random shard `shard_id = Random(0, 19)` (or `user_id % 20`):
  ```sql
  INSERT INTO story_counter_shards (story_id, shard_id, view_count)
  VALUES (101, 7, 1)
  ON CONFLICT (story_id, shard_id)
  DO UPDATE SET view_count = story_counter_shards.view_count + 1;
  ```
  Now **20 independent row locks** exist instead of 1 → **20x write throughput**!
- **On Read:**
  ```sql
  SELECT SUM(view_count) AS total_views
  FROM story_counter_shards
  WHERE story_id = 101;
  ```
  *(Cache the `SUM` in Redis for 2–5 seconds so reads don't scan 20 rows on every request.)*

---

### 4.6 Level 6: Write-Behind Batching (Redis + Periodic DB Flush)

For **ultra-high scale** (100,000+ increments/sec):

```
Client ──▶ API Service ──▶ Redis: INCRBY story:101:views 1   (Sub-millisecond!)
                                   │
                    (Every 5 seconds / Kafka + Flink Tumbling Window)
                                   ▼
                        Worker reads delta (+4,520)
                                   │
                                   ▼
                UPDATE stories SET view_count = view_count + 4520 WHERE id = 101;
```

- **Database load drops by 4,500x** (1 `UPDATE` every 5 seconds instead of 4,520 `UPDATE`s).
- **Important:** Always use `GETDEL` (or Lua `GET` + `SET 0` / `DECRBY` by the exact flushed amount) in Redis so increments arriving *during* the flush are never lost!

---

## 5. Complete ER Diagram (PulseChat)

```mermaid
erDiagram
    USERS ||--|| USER_PROFILES : "1:1 has"
    USERS ||--|| USER_SETTINGS : "1:1 configures"
    USERS ||--o{ STORIES : "1:N posts"
    USERS ||--o{ CONVERSATION_MEMBERS : "M:N joins"
    CONVERSATIONS ||--o{ CONVERSATION_MEMBERS : "M:N contains"
    CONVERSATIONS ||--o{ SMS_MESSAGES : "1:N has"
    USERS ||--o{ SMS_MESSAGES : "1:N sends"
    STORIES ||--o{ STORY_COMMENTS : "1:N receives"
    STORY_COMMENTS ||--o{ STORY_COMMENTS : "1:N replies_to"
    STORIES ||--o{ STORY_LIKES : "1:N gets"
    USERS ||--o{ STORY_LIKES : "1:N gives"
    STORIES ||--o{ STORY_COUNTER_SHARDS : "1:N shards"

    USERS {
        bigint id PK
        varchar phone_number UK
        varchar username UK
        timestamptz deleted_at
    }
    STORIES {
        bigint id PK
        bigint user_id FK
        varchar media_url
        bigint view_count
        bigint like_count
        timestamptz expires_at
    }
    CONVERSATION_MEMBERS {
        bigint conversation_id PK,FK
        bigint user_id PK,FK
        int unread_count
    }
    STORY_COUNTER_SHARDS {
        bigint story_id PK,FK
        smallint shard_id PK
        bigint view_count
        bigint like_count
    }
```

---

## 6. Quick LLD Cheat Sheet

| Question | Answer |
|---|---|
| How do you enforce **1:1** in SQL? | Shared `PRIMARY KEY (user_id)` or `UNIQUE` constraint on the Foreign Key. |
| Where does the FK go in **1:N**? | Always on the **"Many"** side (e.g., `user_id` inside `stories`). |
| How do you model **M:N**? | A **Junction Table** with a Composite `PRIMARY KEY (a_id, b_id)` + reverse index `(b_id, a_id)`. |
| How do you model **Likes on multiple entity types**? | Separate tables (best perf/integrity), Exclusive Arcs (`CHECK` on nullable FKs), or `(target_type, target_id)` (flexible, no FK). |
| How do you expire **24h Stories** cleanly? | **Time-based Partitioning** + `DROP TABLE` old partition (avoid mass `DELETE`). |
| How do you prevent **double-counting likes**? | `INSERT ... ON CONFLICT DO NOTHING` + conditional `UPDATE` in one atomic CTE/transaction. |
| How do you scale **hot counters** in SQL? | **Sharded Counter Table** (`PRIMARY KEY (entity_id, shard_id)`) or **Redis Write-Behind Batching**. |
