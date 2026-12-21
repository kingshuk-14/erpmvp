package org.springframework.security.oauth2.core;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
public final class DelegatingOAuth2TokenValidator<T> implements OAuth2TokenValidator<T> {
    private final List<OAuth2TokenValidator<T>> delegates;
    @SafeVarargs public DelegatingOAuth2TokenValidator(OAuth2TokenValidator<T>... d) { delegates = Arrays.asList(d); }
    public DelegatingOAuth2TokenValidator(Collection<? extends OAuth2TokenValidator<T>> d) { delegates = new ArrayList<>(d); }
    public OAuth2TokenValidatorResult validate(T t) {
        List<OAuth2Error> errs = new ArrayList<>();
        for (OAuth2TokenValidator<T> v : delegates) errs.addAll(v.validate(t).getErrors());
        return OAuth2TokenValidatorResult.failure(errs);
    }
}
