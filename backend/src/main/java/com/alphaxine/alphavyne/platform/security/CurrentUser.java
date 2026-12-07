package com.alphaxine.alphavyne.platform.security;

import com.alphaxine.alphavyne.platform.common.PlatformException;

/** The caller of the current request, bound by the access interceptor. Never set outside it and tests. */
public final class CurrentUser {
    private static final ThreadLocal<Principal> HOLDER = new ThreadLocal<>();

    private CurrentUser() {}

    public static void set(Principal p) { HOLDER.set(p); }

    public static void clear() { HOLDER.remove(); }

    public static Principal require() {
        Principal p = HOLDER.get();
        if (p == null) throw new PlatformException.Unauthorized("Authentication required.");
        return p;
    }

    public static String username() { return require().username(); }

    /** Runs {@code r} as {@code p} (system jobs, tests, AI tool execution) and restores the previous caller. */
    public static <T> T runAs(Principal p, java.util.function.Supplier<T> r) {
        Principal before = HOLDER.get();
        HOLDER.set(p);
        try { return r.get(); }
        finally { if (before == null) HOLDER.remove(); else HOLDER.set(before); }
    }
}
