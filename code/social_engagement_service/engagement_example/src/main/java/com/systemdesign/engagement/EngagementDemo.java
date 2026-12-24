package com.systemdesign.engagement;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class EngagementDemo {

    public static void main(String[] args) throws InterruptedException {
        ShardedLikeCounter shardedCounter = new ShardedLikeCounter(32);
        IdempotentLikeService likeService = new IdempotentLikeService(shardedCounter);

        String viralPostId = "post-worldcup-2026";
        int uniqueUsers = 2_000;
        int attemptsPerUser = 3; // Simulates double-taps & network retries
        int totalRequests = uniqueUsers * attemptsPerUser;

        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch latch = new CountDownLatch(totalRequests);

        for (int u = 0; u < uniqueUsers; u++) {
            String userId = "user-" + u;
            for (int r = 0; r < attemptsPerUser; r++) {
                pool.submit(() -> {
                    try {
                        likeService.like(viralPostId, userId);
                    } finally {
                        latch.countDown();
                    }
                });
            }
        }

        latch.await();
        pool.shutdown();

        System.out.println("Total concurrent requests fired: " + totalRequests);
        System.out.println("Expected unique likes: " + uniqueUsers);
        System.out.println("Actual sharded like count: " + likeService.getLikeCount(viralPostId));
        System.out.println("Has user-42 liked? " + likeService.hasLiked(viralPostId, "user-42"));
    }
}
