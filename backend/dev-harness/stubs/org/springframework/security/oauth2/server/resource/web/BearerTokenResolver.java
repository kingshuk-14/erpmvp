package org.springframework.security.oauth2.server.resource.web;
import jakarta.servlet.http.HttpServletRequest;
public interface BearerTokenResolver { String resolve(HttpServletRequest request); }
