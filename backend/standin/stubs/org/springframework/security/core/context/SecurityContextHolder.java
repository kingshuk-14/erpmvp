package org.springframework.security.core.context;
import org.springframework.security.core.Authentication;
public final class SecurityContextHolder {
    private static final ThreadLocal<SecurityContext> H = ThreadLocal.withInitial(() -> new SecurityContext() {
        Authentication a;
        public Authentication getAuthentication() { return a; }
        public void setAuthentication(Authentication x) { a = x; }
    });
    public static SecurityContext getContext() { return H.get(); }
    public static void clearContext() { H.remove(); }
}
