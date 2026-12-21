package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

/** The 401/403 contract at filter level (bad/expired token, framework-level denial): {"errors":[...]} like every other error. */
@org.springframework.stereotype.Component
public final class ApiSecurityHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex) throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer");
        // never echo library messages (they describe why a token failed to decode)
        write(response, 401, "Authentication required.");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex) throws IOException {
        write(response, 403, "You do not have permission to perform this action.");
    }

    private static void write(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        String id = com.alphaxine.alphavyne.platform.common.http.CorrelationId.current();
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("errors", List.of(message));
        if (id != null) body.put("requestId", id);
        response.getWriter().write(Json.write(body));
    }
}
