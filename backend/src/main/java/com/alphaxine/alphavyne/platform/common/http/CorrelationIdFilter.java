package com.alphaxine.alphavyne.platform.common.http;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Generates (or accepts a well-formed incoming) request id, binds it to the logging context and returns it in the response header, before security and every other filter. */
@Component
@Order(Integer.MIN_VALUE)
public final class CorrelationIdFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String id = CorrelationId.accept(request.getHeader(CorrelationId.HEADER));
        CorrelationId.bind(id);
        response.setHeader(CorrelationId.HEADER, id);
        try { chain.doFilter(request, response); }
        finally { CorrelationId.unbind(); }
    }
}
