package com.systemdesign.engagement;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Eliminates single-row hot-key contention on viral posts by striping each
 * post's like counter across N independent shards.
 */
public class ShardedLikeCounter {

    private final int numShards;
    private final ConcurrentHashMap<String, AtomicLongArray> postShards = new ConcurrentHashMap<>();

    public ShardedLikeCounter(int numShards) {
        this.numShards = numShards;
    }

    public void increment(String postId) {
        AtomicLongArray shards = postShards.computeIfAbsent(postId, k -> new AtomicLongArray(numShards));
        int shardIndex = ThreadLocalRandom.current().nextInt(numShards);
        shards.incrementAndGet(shardIndex);
    }

    public void decrement(String postId) {
        AtomicLongArray shards = postShards.computeIfAbsent(postId, k -> new AtomicLongArray(numShards));
        int shardIndex = ThreadLocalRandom.current().nextInt(numShards);
        shards.decrementAndGet(shardIndex);
    }

    public long getTotalLikes(String postId) {
        AtomicLongArray shards = postShards.get(postId);
        if (shards == null) {
            return 0L;
        }
        long sum = 0L;
        for (int i = 0; i < numShards; i++) {
            sum += shards.get(i);
        }
        return sum;
    }
}
