package com.systemdesign.hashing;

import java.util.HashMap;
import java.util.Map;

public class ConsistentHashingDemo {

    public static void main(String[] args) {
        int totalKeys = 10_000;
        ConsistentHashRing ring = new ConsistentHashRing(150);

        ring.addNode("redis-node-1");
        ring.addNode("redis-node-2");
        ring.addNode("redis-node-3");
        ring.addNode("redis-node-4");

        Map<String, String> before = new HashMap<>();
        Map<String, Integer> distribution = new HashMap<>();
        for (int i = 0; i < totalKeys; i++) {
            String key = "user:session:" + i;
            String node = ring.getNode(key);
            before.put(key, node);
            distribution.merge(node, 1, Integer::sum);
        }

        System.out.println("=== Initial Key Distribution (4 nodes, 150 vNodes each) ===");
        distribution.forEach((node, count) -> System.out.printf("  %s -> %d keys%n", node, count));

        // Simulate adding a 5th node
        ring.addNode("redis-node-5");
        int movedKeys = 0;
        for (int i = 0; i < totalKeys; i++) {
            String key = "user:session:" + i;
            if (!ring.getNode(key).equals(before.get(key))) {
                movedKeys++;
            }
        }

        System.out.printf("%n=== After Adding redis-node-5 ===%n");
        System.out.printf("Keys moved: %d / %d (%.2f%% — ideal K/N = 20.00%%)%n",
                movedKeys, totalKeys, (movedKeys * 100.0) / totalKeys);
    }
}
