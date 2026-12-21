package com.alphaxine.alphavyne.platform.iam.internal;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;

/** Standard bearer resolution, except that the public sign-in endpoints ignore any Authorization header (a stale token must not block login). */
@org.springframework.stereotype.Component
public final class PublicAwareBearerTokenResolver implements BearerTokenResolver {
    static final Set<String> PUBLIC_PATHS = Set.of("/api/auth/login", "/api/auth/mode", "/api/auth/mfa/verify",
            "/api/auth/mfa/enrol", "/api/auth/mfa/enrol/confirm", "/api/auth/service-token");
    private final DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();

    @Override
    public String resolve(HttpServletRequest request) {
        return PUBLIC_PATHS.contains(request.getRequestURI()) ? null : delegate.resolve(request);
    }
}
