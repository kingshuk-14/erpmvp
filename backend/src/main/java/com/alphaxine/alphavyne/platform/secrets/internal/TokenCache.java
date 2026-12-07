package com.alphaxine.alphavyne.platform.secrets.internal;

import java.time.Instant;
import java.util.function.Supplier;

/** Caches a bearer token until shortly before it expires. */
final class TokenCache {
    record Token(String value, Instant expires) {}
    private Token cur;

    synchronized String get(Supplier<Token> loader, Instant now) {
        if (cur == null || cur.expires().isBefore(now.plusSeconds(60))) cur = loader.get();
        return cur == null ? null : cur.value();
    }
}
