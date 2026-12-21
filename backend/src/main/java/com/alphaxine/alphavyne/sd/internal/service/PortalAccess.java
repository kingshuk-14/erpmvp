package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.ratelimit.SlidingWindow;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * The gate in front of the customer portal (WP-13): the master flag {@code sd.portal.enabled} (default off), the allow-list of customer accounts
 * ({@code sd.portal.allowed_customers}, empty = nobody) and the rate limits per account and per client address. Everything fails closed: with the flag off every portal
 * call answers 404 as if the feature did not exist, a customer that is not on the list is refused, a limit of zero or less refuses every request.
 * The limiter is in memory (one instance per process, per-node counts); the edge (nginx, WAF) adds its own limits in front.
 */
@Service
public class PortalAccess {
    public static final String ENABLED = "sd.portal.enabled", ALLOWED = "sd.portal.allowed_customers", RATE_ACCOUNT = "sd.portal.rate_account_per_min", RATE_IP = "sd.portal.rate_ip_per_min", TRUST_PROXY = "sd.portal.trust_proxy";
    private static final long MINUTE = 60_000L;
    private final ConfigApi config;
    private final SlidingWindow window;

    public PortalAccess(ConfigApi config, Clock clock) {
        this.config = config;
        this.window = new SlidingWindow(clock);
    }

    public boolean enabled() { return config.bool(ENABLED, null); }

    /** 404, not 403: a switched-off portal does not announce itself. */
    public void requireEnabled() {
        if (!enabled()) throw new PlatformException.NotFound("The customer portal is not available.");
    }

    public List<String> allowedCustomers() { return config.stringList(ALLOWED, null); }

    public boolean isAllowed(String customer) { return customer != null && allowedCustomers().contains(customer); }

    public void requireAllowed(String customer) {
        if (!isAllowed(customer)) throw new PlatformException.Forbidden("Customer " + customer + " is not on the portal allow-list (sd.portal.allowed_customers).");
    }

    /** The first address of X-Forwarded-For, only when the operator says a trusted proxy sets it (otherwise null: the header is client-controlled and would let a caller pick its own bucket). */
    public String clientOf(String forwardedFor) {
        if (!config.bool(TRUST_PROXY, null) || forwardedFor == null) return null;
        String first = forwardedFor.split(",")[0].trim();
        return first.matches("[0-9a-fA-F:.]{3,45}") ? first : null;
    }

    /** Counts one request against the account and, when the client address is known, against the address; refuses with 429 over either limit. */
    public void throttle(String account, String client) {
        if (!window.allow("account:" + account, config.number(RATE_ACCOUNT, null), MINUTE)) throw new PlatformException(429, "Too many requests from this account. Try again in a minute.");
        if (client != null && !window.allow("ip:" + client, config.number(RATE_IP, null), MINUTE)) throw new PlatformException(429, "Too many requests from this address. Try again in a minute.");
    }
}
