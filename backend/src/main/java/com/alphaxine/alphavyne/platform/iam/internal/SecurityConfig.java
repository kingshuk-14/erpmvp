package com.alphaxine.alphavyne.platform.iam.internal;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * The Spring Security configuration: stateless OAuth2 resource server (JWT) + method-level permission checks.
 *
 * URL-level rules are deliberately "permit": authorisation is declared on each handler (permission lint enforces it)
 * and decided by {@link PermissionAuthorizationManager}, which denies any handler that declares nothing.
 * This class is excluded from the stand-in harness bean graph (no real Spring Security there); it only compiles against
 * hand-written stubs and has never run under real Spring Security.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = false)
public class SecurityConfig {

    @Bean
    public SecurityFilterChain apiSecurity(HttpSecurity http, JwtDecoder decoder,
                                           Converter<org.springframework.security.oauth2.jwt.Jwt, AbstractAuthenticationToken> principalConverter,
                                           ApiSecurityHandlers handlers, PublicAwareBearerTokenResolver resolver) throws Exception {
        http.csrf(c -> c.disable())                       // stateless bearer tokens, no cookies
                .cors(Customizer.withDefaults())          // origins from AppConfig (alphavyne.cors.allowed-origins)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                .exceptionHandling(e -> e.authenticationEntryPoint(handlers).accessDeniedHandler(handlers))
                .oauth2ResourceServer(o -> o.bearerTokenResolver(resolver).authenticationEntryPoint(handlers)
                        .accessDeniedHandler(handlers)
                        .jwt(j -> j.decoder(decoder).jwtAuthenticationConverter(principalConverter)))
                .addFilterAfter(new CurrentUserFilter(), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /** Applies {@link PermissionAuthorizationManager} before every REST handler method. */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public static AuthorizationManagerBeforeMethodInterceptor handlerAccessInterceptor(PermissionAuthorizationManager manager) {
        return new AuthorizationManagerBeforeMethodInterceptor(PermissionAuthorizationManager.handlerPointcut(), manager);
    }
}
