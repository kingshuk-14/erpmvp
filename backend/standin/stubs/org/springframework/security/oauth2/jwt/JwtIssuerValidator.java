package org.springframework.security.oauth2.jwt;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
public final class JwtIssuerValidator implements OAuth2TokenValidator<Jwt> {
    private final String iss;
    public JwtIssuerValidator(String iss) { this.iss = iss; }
    public OAuth2TokenValidatorResult validate(Jwt t) {
        return iss.equals(t.getClaimAsString("iss")) ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "iss", null));
    }
}
