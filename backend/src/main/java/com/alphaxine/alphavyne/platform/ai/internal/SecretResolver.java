package com.alphaxine.alphavyne.platform.ai.internal;

import org.springframework.stereotype.Component;

/** Resolves credential references ("env:NAME") from the process environment at call time. Secrets are never stored, logged or returned by any API. */
@Component
public class SecretResolver {
    /** The environment lookup; tests override it. */
    protected String getenv(String name) { return System.getenv(name); }

    /** @return the value, or null if the variable is not set (the caller then fails the call, sending nothing). */
    public String resolve(String ref) {
        if (ref == null || !ref.startsWith("env:")) return null;
        String v = getenv(ref.substring(4));
        return v == null || v.isBlank() ? null : v;
    }

    /** The i-th reference of a comma list, e.g. "env:A,env:B". */
    public String resolveNth(String refs, int i) {
        if (refs == null || refs.isBlank()) return null;
        String[] p = refs.split(",");
        return i < p.length ? resolve(p[i].trim()) : null;
    }
}
