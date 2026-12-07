package com.alphaxine.alphavyne.platform.iam.internal;

import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.Objects;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;

/** Claim validation rules applied on top of the signature check done by the Nimbus decoders. */
public final class IamJwtValidators {
    private static final OAuth2TokenValidator<Jwt> EXP_REQUIRED = new JwtClaimValidator<Object>("exp", Objects::nonNull);

    private IamJwtValidators() {}

    /** Local tokens: our issuer, exp/nbf with no clock skew allowance. */
    public static OAuth2TokenValidator<Jwt> local(Clock clock) {
        JwtTimestampValidator ts = new JwtTimestampValidator(Duration.ZERO);
        ts.setClock(clock);
        return new DelegatingOAuth2TokenValidator<>(EXP_REQUIRED, ts, new JwtIssuerValidator(LocalTokenService.ISSUER));
    }

    /** IdP tokens: issuer, audience (when configured) and exp/nbf with 60 s skew. */
    public static OAuth2TokenValidator<Jwt> oidc(String issuer, String audience, Clock clock) {
        if (issuer == null || issuer.isBlank()) throw new IllegalStateException("alphavyne.auth.oidc.issuer is required in oidc mode");
        JwtTimestampValidator ts = new JwtTimestampValidator(Duration.ofSeconds(60));
        ts.setClock(clock);
        OAuth2TokenValidator<Jwt> iss = new JwtIssuerValidator(issuer);
        if (audience == null || audience.isBlank()) return new DelegatingOAuth2TokenValidator<>(EXP_REQUIRED, ts, iss);
        OAuth2TokenValidator<Jwt> aud = new JwtClaimValidator<Object>("aud", v ->
                v instanceof String s ? audience.equals(s) : v instanceof Collection<?> c && c.contains(audience));
        return new DelegatingOAuth2TokenValidator<>(EXP_REQUIRED, ts, iss, aud);
    }
}
