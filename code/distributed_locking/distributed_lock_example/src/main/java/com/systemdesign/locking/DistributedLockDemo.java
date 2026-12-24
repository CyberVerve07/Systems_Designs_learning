package com.systemdesign.locking;

public class DistributedLockDemo {

    public static void main(String[] args) throws InterruptedException {
        FencedLockManager lockManager = new FencedLockManager();
        StorageNode storage = new StorageNode();
        String resource = "inventory:sku-99";

        // 1. Worker-1 acquires lock with 200ms TTL -> gets token=1
        FencedLockManager.Lease worker1Lease = lockManager.tryAcquire(resource, "worker-1", 200)
                .orElseThrow();
        System.out.println("Worker-1 acquired lock with fencingToken=" + worker1Lease.fencingToken());

        // 2. Simulate Stop-the-World GC pause on Worker-1 (300ms > 200ms TTL)
        System.out.println("Worker-1 paused (GC)... lease expires!");
        Thread.sleep(300);

        // 3. Worker-2 acquires expired lock -> gets token=2
        FencedLockManager.Lease worker2Lease = lockManager.tryAcquire(resource, "worker-2", 5000)
                .orElseThrow();
        System.out.println("Worker-2 acquired lock with fencingToken=" + worker2Lease.fencingToken());

        // 4. Worker-2 writes safely
        storage.write(resource, "stock=49 (by worker-2)", worker2Lease.fencingToken());

        // 5. Worker-1 wakes up from GC and tries to write with stale token=1
        System.out.println("Worker-1 woke up and attempts stale write...");
        storage.write(resource, "stock=999 (stale worker-1)", worker1Lease.fencingToken());

        System.out.println("Final Storage Value: " + storage.read(resource));
    }
}
