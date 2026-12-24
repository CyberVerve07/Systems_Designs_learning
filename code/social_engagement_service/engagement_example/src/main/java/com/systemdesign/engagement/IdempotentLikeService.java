package com.systemdesign.engagement;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Separates Per-User Reaction State (idempotency) from the Sharded Aggregate Counter.
 */
public class IdempotentLikeService {

    private final ConcurrentHashMap<String, Set<String>> userLikesByPost = new ConcurrentHashMap<>();
    private final ShardedLikeCounter counter;

    public IdempotentLikeService(ShardedLikeCounter counter) {
        this.counter = counter;
    }

    public boolean like(String postId, String userId) {
        Set<String> likers = userLikesByPost.computeIfAbsent(postId, k -> ConcurrentHashMap.newKeySet());
        if (likers.add(userId)) {
            counter.increment(postId);
            return true; // New like recorded
        }
        return false; // Idempotent: duplicate tap/retry ignored
    }

    public boolean unlike(String postId, String userId) {
        Set<String> likers = userLikesByPost.get(postId);
        if (likers != null && likers.remove(userId)) {
            counter.decrement(postId);
            return true;
        }
        return false;
    }

    public boolean hasLiked(String postId, String userId) {
        Set<String> likers = userLikesByPost.get(postId);
        return likers != null && likers.contains(userId);
    }

    public long getLikeCount(String postId) {
        return counter.getTotalLikes(postId);
    }
}
