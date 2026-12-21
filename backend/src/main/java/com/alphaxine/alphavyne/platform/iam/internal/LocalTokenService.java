package com.alphaxine.alphavyne.platform.iam.internal;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

/**
 * Local-login mode: issues HS256 access tokens through Spring Security's {@link JwtEncoder} (Nimbus). The matching
 * decoder (configured in {@link JwtConfig}) accepts only HS256 and issuer {@link #ISSUER}.
 */
public final class LocalTokenService {
    public static final String ISSUER = "alphavyne-local";
    private final JwtEncoder encoder;
    private final Clock clock;
    private final Duration ttl;

    public LocalTokenService(JwtEncoder encoder, Clock clock, Duration ttl) {
        this.encoder = encoder;
        this.clock = clock;
        this.ttl = ttl;
    }

    public Duration defaultTtl() { return ttl; }

    public record Issued(String token, long expiresAtEpochSeconds, String id) {}

    public Issued issue(String userId, String username) { return issue(userId, username, Map.of(), ttl); }

    /** {@code extraClaims} e.g. {@code amr}; {@code lifetime} lets short-lived tokens (MFA challenge) share the signing config. */
    public Issued issue(String userId, String username, Map<String, Object> extraClaims, Duration lifetime) {
        Instant now = clock.instant();
        Instant exp = now.plus(lifetime);
        String jti = UUID.randomUUID().toString();
        JwtClaimsSet.Builder b = JwtClaimsSet.builder().issuer(ISSUER).subject(userId).issuedAt(now).expiresAt(exp)
                .id(jti).claim("preferred_username", username);
        extraClaims.forEach(b::claim);
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), b.build())).getTokenValue();
        return new Issued(token, exp.getEpochSecond(), jti);
    }
}
