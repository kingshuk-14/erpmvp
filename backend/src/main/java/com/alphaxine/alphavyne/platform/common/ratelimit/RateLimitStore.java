package com.alphaxine.alphavyne.platform.common.ratelimit;

/** Shared (database) back end of {@link SlidingWindow}, so that the limit holds across several nodes (PLATFORM-130/133). */
public interface RateLimitStore {
    /** TRUE = hit recorded and within the limit; FALSE = refused; null = the shared limiter is switched off, use the per-node counter. */
    Boolean hit(String bucket, String key, long limit, long windowMs, long nowMs);
}
