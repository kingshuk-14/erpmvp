package org.springframework.security.oauth2.core;
public interface OAuth2TokenValidator<T> { OAuth2TokenValidatorResult validate(T token); }
