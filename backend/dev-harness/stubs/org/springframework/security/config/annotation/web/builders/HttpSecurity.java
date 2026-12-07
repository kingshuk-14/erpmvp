package org.springframework.security.config.annotation.web.builders;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
/** STUB of the HttpSecurity DSL: only the calls SecurityConfig makes; every call is a no-op that returns this. */
public class HttpSecurity {
    public static class Csrf { public Csrf disable() { return this; } }
    public static class Session { public Session sessionCreationPolicy(SessionCreationPolicy p) { return this; } }
    public static class Url { public Url permitAll() { return this; } }
    public static class Registry { public Url anyRequest() { return new Url(); } }
    public static class Exc {
        public Exc authenticationEntryPoint(AuthenticationEntryPoint e) { return this; }
        public Exc accessDeniedHandler(AccessDeniedHandler h) { return this; }
    }
    public static class Jwt {
        public Jwt decoder(JwtDecoder d) { return this; }
        public Jwt jwtAuthenticationConverter(org.springframework.core.convert.converter.Converter<org.springframework.security.oauth2.jwt.Jwt, ? extends org.springframework.security.authentication.AbstractAuthenticationToken> c) { return this; }
    }
    public static class Rs {
        public Rs bearerTokenResolver(BearerTokenResolver r) { return this; }
        public Rs authenticationEntryPoint(AuthenticationEntryPoint e) { return this; }
        public Rs accessDeniedHandler(AccessDeniedHandler h) { return this; }
        public Rs jwt(Customizer<Jwt> c) { return this; }
    }
    public HttpSecurity csrf(Customizer<Csrf> c) { return this; }
    public HttpSecurity cors(Customizer<Object> c) { return this; }
    public HttpSecurity sessionManagement(Customizer<Session> c) { return this; }
    public HttpSecurity authorizeHttpRequests(Customizer<Registry> c) { return this; }
    public HttpSecurity exceptionHandling(Customizer<Exc> c) { return this; }
    public HttpSecurity oauth2ResourceServer(Customizer<Rs> c) { return this; }
    public HttpSecurity addFilterAfter(Object filter, Class<?> after) { return this; }
    public SecurityFilterChain build() { return new SecurityFilterChain() {}; }
}
