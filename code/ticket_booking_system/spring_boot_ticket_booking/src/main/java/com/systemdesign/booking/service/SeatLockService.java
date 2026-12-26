package com.systemdesign.booking.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;

/**
 * Redis Distributed Lock front-end guard (SET key val NX EX 420).
 * Absorbs flash-sale traffic spikes in <2ms before hitting the database.
 * Gracefully degrades to DB-only locking if Redis is unavailable.
 */
@Service
public class SeatLockService {

    private static final Logger log = LoggerFactory.getLogger(SeatLockService.class);
    private static final String LOCK_PREFIX = "seat:lock:";

    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;

    public SeatLockService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public boolean tryAcquireFastLock(String seatId, String userId, Duration ttl) {
        try {
            Boolean acquired = redisTemplate.opsForValue()
                    .setIfAbsent(LOCK_PREFIX + seatId, userId, ttl);
            return Boolean.TRUE.equals(acquired);
        } catch (Exception ex) {
            // Graceful degradation: DB atomic conditional UPDATE remains the final source of truth
            log.warn("Redis unavailable for seatId={}, falling back to DB atomic lock: {}", seatId, ex.getMessage());
            return true;
        }
    }

    public void releaseFastLock(String seatId, String userId) {
        try {
            redisTemplate.execute(UNLOCK_SCRIPT, Collections.singletonList(LOCK_PREFIX + seatId), userId);
        } catch (Exception ex) {
            log.warn("Failed to release Redis lock for seatId={}: {}", seatId, ex.getMessage());
        }
    }
}
