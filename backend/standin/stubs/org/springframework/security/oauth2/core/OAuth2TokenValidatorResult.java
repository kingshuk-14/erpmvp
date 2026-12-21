package org.springframework.security.oauth2.core;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
public final class OAuth2TokenValidatorResult {
    private final List<OAuth2Error> errors;
    private OAuth2TokenValidatorResult(List<OAuth2Error> e) { errors = e; }
    public static OAuth2TokenValidatorResult success() { return new OAuth2TokenValidatorResult(List.of()); }
    public static OAuth2TokenValidatorResult failure(OAuth2Error... e) { return new OAuth2TokenValidatorResult(Arrays.asList(e)); }
    public static OAuth2TokenValidatorResult failure(Collection<OAuth2Error> e) { return new OAuth2TokenValidatorResult(List.copyOf(e)); }
    public boolean hasErrors() { return !errors.isEmpty(); }
    public Collection<OAuth2Error> getErrors() { return errors; }
}
