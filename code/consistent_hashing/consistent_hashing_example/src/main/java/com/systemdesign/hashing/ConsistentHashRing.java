package com.systemdesign.hashing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Production-style Consistent Hash Ring with Virtual Nodes (vNodes).
 * Uses MD5 32-bit projection onto a TreeMap for O(log(N * V)) clockwise lookup.
 */
public class ConsistentHashRing {

    private final int virtualNodesPerServer;
    private final NavigableMap<Long, String> ring = new TreeMap<>();

    public ConsistentHashRing(int virtualNodesPerServer) {
        if (virtualNodesPerServer <= 0) {
            throw new IllegalArgumentException("virtualNodesPerServer must be > 0");
        }
        this.virtualNodesPerServer = virtualNodesPerServer;
    }

    public void addNode(String nodeId) {
        for (int i = 0; i < virtualNodesPerServer; i++) {
            long hash = hash(nodeId + "#vnode-" + i);
            ring.put(hash, nodeId);
        }
    }

    public void removeNode(String nodeId) {
        for (int i = 0; i < virtualNodesPerServer; i++) {
            long hash = hash(nodeId + "#vnode-" + i);
            ring.remove(hash);
        }
    }

    public String getNode(String key) {
        if (ring.isEmpty()) {
            throw new IllegalStateException("Hash ring is empty");
        }
        long keyHash = hash(key);
        Map.Entry<Long, String> entry = ring.ceilingEntry(keyHash);
        // Wrap around to the first node on the ring if past the highest hash
        return (entry != null) ? entry.getValue() : ring.firstEntry().getValue();
    }

    private long hash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return ((long) (digest[0] & 0xFF) << 24)
                    | ((long) (digest[1] & 0xFF) << 16)
                    | ((long) (digest[2] & 0xFF) << 8)
                    | (digest[3] & 0xFF);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 algorithm unavailable", e);
        }
    }
}
