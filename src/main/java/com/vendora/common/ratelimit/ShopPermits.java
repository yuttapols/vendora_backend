package com.vendora.common.ratelimit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// A cap on how many of one costly job a single shop may run at once, on top of the global semaphore of the
// caller, so one shop cannot take every slot (security review I4-S L1, L5). Counts of this process only; one
// API instance.
public final class ShopPermits {

    private final int perShop;
    // Only shops with a job running are in the map.
    private final Map<Long, Integer> running = new ConcurrentHashMap<>();

    public ShopPermits(int perShop) {
        this.perShop = perShop;
    }

    public boolean tryAcquire(long companyId) {
        boolean[] acquired = {false};
        running.compute(companyId, (id, n) -> {
            int now = n == null ? 0 : n;
            if (now >= perShop) {
                return n;
            }
            acquired[0] = true;
            return now + 1;
        });
        return acquired[0];
    }

    // Call once for every tryAcquire that returned true.
    public void release(long companyId) {
        running.computeIfPresent(companyId, (id, n) -> n <= 1 ? null : n - 1);
    }
}
