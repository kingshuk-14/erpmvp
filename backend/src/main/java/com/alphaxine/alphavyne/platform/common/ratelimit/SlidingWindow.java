package com.alphaxine.alphavyne.platform.common.ratelimit;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * In-memory sliding-window counter per key, with a bounded number of keys so that a flood of distinct keys cannot exhaust memory (it then refuses new keys: fail closed).
 * One instance per process: with several nodes the limits apply per node. Used by the customer portal (WP-13); the careers site keeps its own copy in hcm.
 */
public final class SlidingWindow {
    private static final int MAX_KEYS = 20000;
    private final Clock clock;
    private final Map<String, ArrayDeque<Long>> hits = new HashMap<>();
    private static volatile RateLimitStore shared;
    private final String bucket;

    public SlidingWindow(Clock clock) { this(clock, "default"); }

    /** {@code bucket} names this limiter in the shared store, so that two limiters never share counters. */
    public SlidingWindow(Clock clock, String bucket) { this.clock = clock; this.bucket = bucket; }

    /** Set once by the ops module at start-up. The store itself decides (switch ops.ratelimit.shared_enabled) whether it answers. */
    public static void useShared(RateLimitStore store) { shared = store; }

    /** Records a hit and returns true if the key is still within {@code limit} hits per {@code windowMs}; a refused hit is not recorded. A limit of zero or less refuses everything. */
    public synchronized boolean allow(String key, long limit, long windowMs) {
        if (limit <= 0) return false;
        long now = clock.millis();
        RateLimitStore st = shared;
        if (st != null) {
            Boolean r;
            try { r = st.hit(bucket, key, limit, windowMs, now); } catch (RuntimeException e) { return false; }   // fail closed when the shared store is unreachable
            if (r != null) return r;
        }
        if (hits.size() >= MAX_KEYS && !hits.containsKey(key)) {
            hits.values().removeIf(q -> q.isEmpty() || now - q.peekLast() > windowMs);
            if (hits.size() >= MAX_KEYS) return false;
        }
        ArrayDeque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!q.isEmpty() && now - q.peekFirst() >= windowMs) q.pollFirst();
        if (q.size() >= limit) return false;
        q.addLast(now);
        return true;
    }
}
