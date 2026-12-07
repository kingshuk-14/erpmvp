package org.springframework.security.oauth2.jwt;
import java.util.function.Predicate;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
public final class JwtClaimValidator<T> implements OAuth2TokenValidator<Jwt> {
    private final String claim; private final Predicate<T> test;
    public JwtClaimValidator(String claim, Predicate<T> test) { this.claim = claim; this.test = test; }
    @SuppressWarnings("unchecked")
    public OAuth2TokenValidatorResult validate(Jwt t) {
        return test.test((T) t.getClaims().get(claim)) ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", claim, null));
    }
}
