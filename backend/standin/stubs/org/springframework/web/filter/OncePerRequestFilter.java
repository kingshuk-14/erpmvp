package org.springframework.web.filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
public abstract class OncePerRequestFilter {
    protected abstract void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException;
    public final void doFilter(HttpServletRequest rq, HttpServletResponse rs, FilterChain c) throws ServletException, IOException { doFilterInternal(rq, rs, c); }
}
