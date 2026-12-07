package org.springframework.security.oauth2.server.resource.web;
import jakarta.servlet.http.HttpServletRequest;
public class DefaultBearerTokenResolver implements BearerTokenResolver {
    public String resolve(HttpServletRequest r) {
        String h = r.getHeader("Authorization");
        return h != null && h.regionMatches(true, 0, "Bearer ", 0, 7) && h.substring(7).trim().length() > 0 ? h.substring(7).trim() : null;
    }
}
