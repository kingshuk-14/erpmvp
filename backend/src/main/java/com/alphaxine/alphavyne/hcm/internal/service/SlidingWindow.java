package com.alphaxine.alphavyne.hcm.internal.service;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** In-memory sliding-window counter per key, with a bounded number of keys so that a flood of distinct keys cannot exhaust memory. One instance per process: with several nodes the limits apply per node. */
public final class SlidingWindow {
    private static final int MAX_KEYS = 20000;
    private final Clock clock;
    private final Map<String, ArrayDeque<Long>> hits = new HashMap<>();

    public SlidingWindow(Clock clock) { this.clock = clock; }

    /** Records a hit and returns true if the key is still within {@code limit} hits per {@code windowMs}; a refused hit is not recorded. */
    public synchronized boolean allow(String key, long limit, long windowMs) {
        long now = clock.millis();
        if (hits.size() >= MAX_KEYS && !hits.containsKey(key)) {
            hits.values().removeIf(q -> q.isEmpty() || now - q.peekLast() > windowMs);
            if (hits.size() >= MAX_KEYS) return false;      // fail closed under a key flood
        }
        ArrayDeque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!q.isEmpty() && now - q.peekFirst() >= windowMs) q.pollFirst();
        if (q.size() >= limit) return false;
        q.addLast(now);
        return true;
    }

    /** Hits currently inside the window (for tests and counters). */
    public synchronized int count(String key, long windowMs) {
        ArrayDeque<Long> q = hits.get(key);
        if (q == null) return 0;
        long now = clock.millis();
        return (int) q.stream().filter(t -> now - t < windowMs).count();
    }
}
