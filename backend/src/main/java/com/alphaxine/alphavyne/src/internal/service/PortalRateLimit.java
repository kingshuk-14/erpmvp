package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.ratelimit.SlidingWindow;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcW2;
import java.time.Clock;
import org.springframework.stereotype.Component;

/** SRC-050: a per-login request limit for the supplier portal, using the platform sliding window (shared across nodes when the ops module switches the shared limiter on). Off while src.portal.rate_limit_per_minute is 0. */
@Component
public class PortalRateLimit {
    private final ConfigApi config;
    private final SlidingWindow window;

    public PortalRateLimit(ConfigApi config, Clock clock) { this.config = config; this.window = new SlidingWindow(clock, "src-portal"); }

    public void check(Principal p) {
        long limit = config.number(SrcW2.CFG_PORTAL_RATE, null);
        if (limit <= 0) return;
        if (!window.allow(p.username(), limit, 60_000)) throw new PlatformException.Conflict("Too many requests; wait a minute and try again.");
    }
}
