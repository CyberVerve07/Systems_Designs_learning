package com.systemdesign.locking;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Storage Node that enforces Fencing Token monotonicity to prevent split-brain writes.
 */
public class StorageNode {

    private final Map<String, Long> lastAcceptedToken = new ConcurrentHashMap<>();
    private final Map<String, String> dataStore = new ConcurrentHashMap<>();

    public synchronized boolean write(String key, String value, long fencingToken) {
        long lastToken = lastAcceptedToken.getOrDefault(key, 0L);
        if (fencingToken <= lastToken) {
            System.out.printf("  [Storage] REJECTED stale write for '%s' (token=%d <= lastAccepted=%d)%n",
                    key, fencingToken, lastToken);
            return false;
        }
        lastAcceptedToken.put(key, fencingToken);
        dataStore.put(key, value);
        System.out.printf("  [Storage] ACCEPTED write for '%s' = '%s' (token=%d)%n",
                key, value, fencingToken);
        return true;
    }

    public String read(String key) {
        return dataStore.get(key);
    }
}
