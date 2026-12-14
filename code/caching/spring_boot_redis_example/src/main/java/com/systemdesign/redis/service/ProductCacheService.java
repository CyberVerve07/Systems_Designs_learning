package com.systemdesign.redis.service;

import com.systemdesign.redis.model.Product;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Demonstrates production Redis patterns in Spring Boot:
 * 1. Cache-Aside with Cache Penetration (null marker) & Avalanche (TTL Jitter) protection
 * 2. Thundering Herd / Cache Stampede prevention via Distributed Mutex (SETNX + Lua unlock)
 * 3. Atomic Counter (INCRBY) & ZSET Leaderboard (ZINCRBY / ZREVRANGE)
 * 4. Declarative @Cacheable / @CacheEvict
 */
@Service
public class ProductCacheService {

    private static final String PRODUCT_KEY_PREFIX = "product:";
    private static final String LOCK_KEY_PREFIX = "lock:product:";
    private static final String LEADERBOARD_KEY = "leaderboard:product_views";
    private static final String NULL_MARKER = "__NULL__";
    private static final Duration BASE_TTL = Duration.ofMinutes(10);

    // Lua script for safe lock release: delete ONLY if lock value matches our UUID
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final RedisTemplate<String, Object> redisTemplate;
    private final StringRedisTemplate stringRedisTemplate;

    // Simulated Database store
    private final Map<String, Product> simulatedDb = new ConcurrentHashMap<>(Map.of(
            "p101", new Product("p101", "MacBook Pro M4", new BigDecimal("1999.00"), 150),
            "p102", new Product("p102", "Mechanical Keyboard", new BigDecimal("149.00"), 85)
    ));

    public ProductCacheService(RedisTemplate<String, Object> redisTemplate,
                               StringRedisTemplate stringRedisTemplate) {
        this.redisTemplate = redisTemplate;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    /**
     * Cache-Aside with Thundering Herd Mutex + Null Caching + Jittered TTL.
     */
    public Optional<Product> getProductWithStampedeProtection(String productId) {
        String cacheKey = PRODUCT_KEY_PREFIX + productId;

        // 1. Fast path: read from Redis
        Object cached = redisTemplate.opsForValue().get(cacheKey);
        if (cached != null) {
            if (NULL_MARKER.equals(cached)) {
                return Optional.empty(); // Prevent Cache Penetration
            }
            return Optional.of((Product) cached);
        }

        // 2. Cache Miss: acquire Distributed Mutex to prevent Thundering Herd
        String lockKey = LOCK_KEY_PREFIX + productId;
        String lockToken = UUID.randomUUID().toString();
        Boolean acquired = stringRedisTemplate.opsForValue()
                .setIfAbsent(lockKey, lockToken, Duration.ofSeconds(5));

        if (Boolean.TRUE.equals(acquired)) {
            try {
                // Double-check cache after acquiring lock
                Object rechecked = redisTemplate.opsForValue().get(cacheKey);
                if (rechecked != null) {
                    return NULL_MARKER.equals(rechecked)
                            ? Optional.empty()
                            : Optional.of((Product) rechecked);
                }

                // 3. Query Database (only 1 thread reaches here!)
                Product fromDb = simulatedDb.get(productId);
                if (fromDb == null) {
                    // Cache NULL marker for 60s to stop Cache Penetration attacks
                    redisTemplate.opsForValue().set(cacheKey, NULL_MARKER, Duration.ofSeconds(60));
                    return Optional.empty();
                }

                // 4. Add TTL Jitter (0..120s) to prevent Cache Avalanche
                Duration jitteredTtl = BASE_TTL.plusSeconds(ThreadLocalRandom.current().nextInt(0, 120));
                redisTemplate.opsForValue().set(cacheKey, fromDb, jitteredTtl);
                return Optional.of(fromDb);
            } finally {
                // 5. Release lock safely via Lua script
                stringRedisTemplate.execute(UNLOCK_SCRIPT, Collections.singletonList(lockKey), lockToken);
            }
        } else {
            // Another thread is rebuilding the cache: brief backoff and retry
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return getProductWithStampedeProtection(productId);
        }
    }

    /**
     * Atomic counter increment + ZSET leaderboard update.
     */
    public long recordProductView(String productId) {
        Long newViews = stringRedisTemplate.opsForValue()
                .increment("product:views:" + productId);
        stringRedisTemplate.opsForZSet().incrementScore(LEADERBOARD_KEY, productId, 1.0);
        return newViews != null ? newViews : 0L;
    }

    /**
     * Top-N trending products from Redis Sorted Set (ZSET).
     */
    public Set<String> getTopTrendingProducts(int limit) {
        return stringRedisTemplate.opsForZSet()
                .reverseRange(LEADERBOARD_KEY, 0, limit - 1);
    }

    /**
     * Declarative Spring Cache example (@Cacheable).
     */
    @Cacheable(cacheNames = "hot-products", key = "#productId", unless = "#result == null")
    public Product getProductDeclarative(String productId) {
        return simulatedDb.get(productId);
    }

    /**
     * Write-invalidate pattern: update DB first, then evict cache.
     */
    @CacheEvict(cacheNames = "hot-products", key = "#product.id")
    public Product updateProduct(Product product) {
        simulatedDb.put(product.getId(), product);
        redisTemplate.delete(PRODUCT_KEY_PREFIX + product.getId());
        return product;
    }
}
