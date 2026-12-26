# 🎟️ Ticket Booking System Design (RedBus / BookMyShow) — Two-Phase Seat Reservation

> **Core Rule:** **NEVER** hold a database pessimistic lock (`SELECT ... FOR UPDATE`) or an open DB transaction during a 7-minute payment window. Doing so exhausts your HikariCP connection pool in seconds. Instead, use a **Two-Phase Reservation Pattern**: **Redis Fast-Path Lock + Millisecond Atomic Conditional DB Update**.

---

## 📌 Table of Contents
1. [Why Pessimistic Locks (`SELECT ... FOR UPDATE`) Destroy Availability](#1-why-pessimistic-locks-select--for-update-destroy-availability)
2. [Two-Phase Reservation Architecture](#2-two-phase-reservation-architecture)
3. [Phase 1: Atomic Conditional Hold (Millisecond DB Transaction)](#3-phase-1-atomic-conditional-hold-millisecond-db-transaction)
4. [Phase 2: Payment Confirmation & Late-Webhook Refund Edge Case](#4-phase-2-payment-confirmation--late-webhook-refund-edge-case)
5. [Redis Distributed Lock Front-End Guard](#5-redis-distributed-lock-front-end-guard)
6. [Multi-Seat Booking & Deadlock Prevention](#6-multi-seat-booking--deadlock-prevention)
7. [Spring Boot 3 Implementation](#7-spring-boot-3-implementation)

---

## 1. Why Pessimistic Locks (`SELECT ... FOR UPDATE`) Destroy Availability

Suppose your service has a **HikariCP pool of 20 DB connections** and a user takes **7 minutes (420 seconds)** to complete UPI/card payment:
- If you keep a transaction open during payment:
  $$\text{Max Throughput} = \frac{20 \text{ connections}}{420 \text{ seconds}} \approx \mathbf{0.047 \text{ bookings/sec}}$$
- **21 concurrent users** clicking "Book" will **100% exhaust the connection pool** — crashing the entire app with `SQLTransientConnectionException: Connection is not available`!

---

## 2. Two-Phase Reservation Architecture

```mermaid
sequenceDiagram
    autonumber
    actor U1 as User 1
    actor U2 as User 2
    participant API as Booking Service
    participant Redis as Redis (SET NX EX 420)
    participant DB as PostgreSQL / MySQL

    par Concurrent Seat Click (Seat A1)
        U1->>API: POST /hold (seat=A1, user=U1)
        U2->>API: POST /hold (seat=A1, user=U2)
    end

    API->>Redis: SET lock:A1 U1 NX EX 420 -> OK
    API->>Redis: SET lock:A1 U2 NX EX 420 -> nil (Rejected in <2ms!)
    API-->>U2: 409 Conflict (Seat temporarily held)

    API->>DB: Atomic UPDATE seats SET status='HELD', held_until=NOW()+7m WHERE id='A1' AND (status='AVAILABLE' OR held_until < NOW())
    DB-->>API: 1 row affected (Committed in ~3ms!)
    API-->>U1: 200 OK (Proceed to 7-min Payment Gateway)

    Note over U1,DB: 7-minute payment window (ZERO DB connections held!)

    U1->>API: Payment Webhook -> POST /confirm (seat=A1, user=U1)
    API->>DB: Atomic UPDATE seats SET status='BOOKED' WHERE id='A1' AND status='HELD' AND held_by='U1' AND held_until >= NOW()
    DB-->>API: 1 row affected
    API-->>U1: 200 OK (Ticket Confirmed!)
```

---

## 3. Phase 1: Atomic Conditional Hold (Millisecond DB Transaction)

Even without Redis, the database guarantees **zero double-booking** using a single atomic conditional `UPDATE` (no `SELECT ... FOR UPDATE` needed, transaction closes in `< 5ms`):

```sql
UPDATE seats
SET status     = 'HELD',
    held_by    = :userId,
    held_until = :heldUntil,   -- NOW() + 7 minutes
    version    = version + 1
WHERE id = :seatId
  AND (
      status = 'AVAILABLE'
      OR (status = 'HELD' AND held_until < :now) -- Lazy expiry if sweeper hasn't run yet!
  );
```

- **User 1** gets `rowsAffected = 1` → proceeds to payment.
- **User 2** gets `rowsAffected = 0` → immediately receives `409 Conflict`.
- **Lazy Expiry Advantage:** Even if the background sweeper hasn't reset an expired `HELD` seat yet, `held_until < :now` allows the next user to claim it immediately!

---

## 4. Phase 2: Payment Confirmation & Late-Webhook Refund Edge Case

When the payment gateway calls our webhook:

```sql
UPDATE seats
SET status     = 'BOOKED',
    held_by    = :userId,
    held_until = NULL,
    version    = version + 1
WHERE id         = :seatId
  AND status     = 'HELD'
  AND held_by    = :userId
  AND held_until >= :now;
```

### What if User 1 pays at `7m 05s` (after expiry)?
1. At `7m 01s`, User 2 claimed the seat (`held_by = 'U2'`).
2. At `7m 05s`, User 1's payment succeeds and hits `/confirm`.
3. The conditional `UPDATE` checks `held_by = 'U1' AND held_until >= :now` → returns **`0 rows affected`**!
4. Backend catches `0 rows affected` and triggers an **Automatic Payment Refund** for User 1 — **zero double-booking**!

---

## 5. Redis Distributed Lock Front-End Guard

During a **flash-sale concert (Coldplay / IPL Finals)**, 50,000 users click the same front-row seat simultaneously:
- Placing `SET lock:show1:A1 user1 NX EX 420` in Redis absorbs 49,999 duplicate clicks in **< 2ms** before they ever touch the database!
- **Graceful Degradation:** If Redis is temporarily down or times out, the service **falls back directly to the DB atomic conditional `UPDATE`**, because the database is the final source of truth.
- **Safe Unlock (Lua Script):** Only delete the Redis key if its value equals `userId` (prevents User 1 from deleting User 2's lock).

---

## 6. Multi-Seat Booking & Deadlock Prevention

When a user selects **multiple seats** (e.g., `A2, A1, A3` on BookMyShow):
1. **Sort seat IDs** (`A1, A2, A3`) before updating to prevent circular lock deadlocks between concurrent users.
2. Run inside a single short `@Transactional` block: if **any** seat returns `0 rows affected`, throw `SeatConflictException` so the entire transaction **rolls back** (all-or-nothing!).

---

## 7. Spring Boot 3 Implementation

A complete, runnable **Spring Boot 3 + JPA + H2 + Redis** implementation is available here:
👉 [`code/ticket_booking_system/spring_boot_ticket_booking/`](../../code/ticket_booking_system/spring_boot_ticket_booking/)
