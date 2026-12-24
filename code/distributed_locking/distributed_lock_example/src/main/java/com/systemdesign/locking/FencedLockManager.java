package com.systemdesign.locking;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Simulates a consensus-backed Lock Service (like etcd/ZooKeeper) that issues
 * time-bounded leases paired with strictly increasing Fencing Tokens.
 */
public class FencedLockManager {

    public record Lease(String resourceKey, String ownerId, long fencingToken, long expiresAtMs) {
    }

    private final AtomicLong tokenGenerator = new AtomicLong(0);
    private final Map<String, Lease> activeLeases = new ConcurrentHashMap<>();

    public synchronized Optional<Lease> tryAcquire(String resourceKey, String ownerId, long ttlMs) {
        long now = System.currentTimeMillis();
        Lease current = activeLeases.get(resourceKey);

        if (current != null && current.expiresAtMs() > now) {
            return Optional.empty(); // Lock is still held by a live lease
        }

        long nextToken = tokenGenerator.incrementAndGet();
        Lease newLease = new Lease(resourceKey, ownerId, nextToken, now + ttlMs);
        activeLeases.put(resourceKey, newLease);
        return Optional.of(newLease);
    }

    public synchronized boolean release(String resourceKey, String ownerId, long fencingToken) {
        Lease current = activeLeases.get(resourceKey);
        if (current != null && current.ownerId().equals(ownerId) && current.fencingToken() == fencingToken) {
            activeLeases.remove(resourceKey);
            return true;
        }
        return false;
    }
}
