package org.springframework.security.oauth2.jwt;
import java.time.Clock;
import java.time.Duration;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
public final class JwtTimestampValidator implements OAuth2TokenValidator<Jwt> {
    private final Duration skew; private Clock clock = Clock.systemUTC();
    public JwtTimestampValidator() { this(Duration.ofSeconds(60)); }
    public JwtTimestampValidator(Duration skew) { this.skew = skew; }
    public void setClock(Clock c) { clock = c; }
    public OAuth2TokenValidatorResult validate(Jwt t) {
        long now = clock.instant().getEpochSecond(), s = skew.getSeconds();
        if (t.getExpiresAt() == null) return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "exp missing", null));
        if (now > t.getExpiresAt().getEpochSecond() + s) return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "expired", null));
        if (t.getNotBefore() != null && now + s < t.getNotBefore().getEpochSecond()) return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "nbf", null));
        return OAuth2TokenValidatorResult.success();
    }
}
