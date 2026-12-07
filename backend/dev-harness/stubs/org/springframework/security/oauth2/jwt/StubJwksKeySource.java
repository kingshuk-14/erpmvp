package org.springframework.security.oauth2.jwt;

import com.alphaxine.alphavyne.platform.common.Json;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Fetches the IdP's JWKS over HTTP(S), caches it, and refreshes (rate-limited) when an unknown kid appears. */
/** STUB support for the stub NimbusJwtDecoder.withJwkSetUri: fetch + cache + rate-limited refresh on unknown kid. */
final class StubJwksKeySource {
    private static final long MIN_REFRESH_SECONDS = 30;
    private final URI jwksUri;
    private final Clock clock;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private volatile Map<String, PublicKey> cache = Map.of();
    private volatile long lastFetch = 0;

    StubJwksKeySource(String jwksUri, Clock clock) {
        this.jwksUri = URI.create(jwksUri);
        this.clock = clock;
    }

    PublicKey key(String kid) {
        PublicKey k = cache.get(kid);
        if (k != null) return k;
        refresh();
        return cache.get(kid);
    }

    private synchronized void refresh() {
        long now = clock.instant().getEpochSecond();
        if (now - lastFetch < MIN_REFRESH_SECONDS) return;
        lastFetch = now;
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(jwksUri).timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 200) cache = parse(r.body());
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            // keep the previous cache; verification of unknown kids fails closed
        }
    }

    /** Parses a JWKS document into RSA public keys by kid. Package-private for tests. */
    static Map<String, PublicKey> parse(String jwks) {
        Map<String, PublicKey> out = new HashMap<>();
        Object keys = Json.parseObject(jwks).get("keys");
        if (!(keys instanceof List<?> list)) return out;
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> m) || !"RSA".equals(m.get("kty")) || !(m.get("kid") instanceof String kid)) continue;
            if (m.get("use") != null && !"sig".equals(m.get("use"))) continue;
            try {
                BigInteger n = new BigInteger(1, Base64.getUrlDecoder().decode(String.valueOf(m.get("n"))));
                BigInteger e = new BigInteger(1, Base64.getUrlDecoder().decode(String.valueOf(m.get("e"))));
                out.put(kid, KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, e)));
            } catch (GeneralSecurityException | IllegalArgumentException ex) {
                // skip malformed key
            }
        }
        return out;
    }
}
