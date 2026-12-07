package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.PublicEndpoint;
import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AccessPolicyTest {
    static class Sample {
        @PublicEndpoint public void pub() {}
        @RequireAuthenticated public void auth() {}
        @RequirePermission("fi.journal.post") public void perm() {}
        public void none() {}
        @RequireAuthenticated @RequirePermission("fi.journal.post") public void both() {}
        @PublicEndpoint @RequireAuthenticated public void pubAndAuth() {}
    }

    @org.springframework.web.bind.annotation.RestController
    public static class Handlers {
        @org.springframework.web.bind.annotation.GetMapping("") @PublicEndpoint public void pub() {}
        @org.springframework.web.bind.annotation.GetMapping("") @RequirePermission("fi.journal.post") public void perm() {}
        @org.springframework.web.bind.annotation.GetMapping("") public void none() {}
        public void helper() {}
    }

    private static AccessPolicy.Requirement req(String m) throws Exception { return AccessPolicy.requirementOf(Sample.class.getMethod(m)); }

    private final Principal poster = TestEnv.principal("p", Set.of("fi.journal.post"), Map.of());
    private final Principal nobody = TestEnv.principal("n", Set.of(), Map.of());

    @Test void classifiesDeclarations() throws Exception {
        assertEquals(AccessPolicy.Kind.PUBLIC, req("pub").kind());
        assertEquals(AccessPolicy.Kind.AUTHENTICATED, req("auth").kind());
        assertEquals(AccessPolicy.Kind.PERMISSION, req("perm").kind());
        assertEquals("fi.journal.post", req("perm").permission());
    }

    @Test void undeclaredOrAmbiguousFailsClosed() throws Exception {
        for (String m : new String[] {"none", "both", "pubAndAuth"}) {
            assertEquals(AccessPolicy.Kind.UNDECLARED, req(m).kind(), m);
            assertThrows(PlatformException.Forbidden.class, () -> AccessPolicy.enforce(req(m), poster));
        }
    }

    @Test void enforcesAuthenticationAndPermission() throws Exception {
        AccessPolicy.enforce(req("pub"), null);
        assertThrows(PlatformException.Unauthorized.class, () -> AccessPolicy.enforce(req("auth"), null));
        AccessPolicy.enforce(req("auth"), nobody);
        assertThrows(PlatformException.Unauthorized.class, () -> AccessPolicy.enforce(req("perm"), null));
        assertThrows(PlatformException.Forbidden.class, () -> AccessPolicy.enforce(req("perm"), nobody));
        AccessPolicy.enforce(req("perm"), poster);
    }

    @Test void bearerHeaderParsing() {
        var r = new PublicAwareBearerTokenResolver();
        assertEquals("abc", r.resolve(request("/api/x", "Bearer abc")));
        assertEquals("abc.def_123-456", r.resolve(request("/api/x", "Bearer abc.def_123-456")));
        for (String bad : new String[] {null, "", "Basic abc"}) assertNull(r.resolve(request("/api/x", bad)));
        for (String malformed : new String[] {"Bearer", "bearer  abc "}) {
            assertThrows(org.springframework.security.oauth2.core.OAuth2AuthenticationException.class,
                    () -> r.resolve(request("/api/x", malformed)));
        }
        // the sign-in endpoints ignore a stale Authorization header
        assertNull(r.resolve(request("/api/auth/login", "Bearer abc")));
        assertNull(r.resolve(request("/api/auth/mode", "Bearer abc")));
    }

    private static jakarta.servlet.http.HttpServletRequest request(String uri, String auth) {
        return (jakarta.servlet.http.HttpServletRequest) java.lang.reflect.Proxy.newProxyInstance(
                jakarta.servlet.http.HttpServletRequest.class.getClassLoader(),
                new Class<?>[] { jakarta.servlet.http.HttpServletRequest.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getHeader" -> auth;
                    case "getRequestURI" -> uri;
                    default -> null;
                });
    }

    @Test void methodSecurityManagerAppliesTheSamePolicyAndKeepsTheErrorContract() throws Exception {
        var mgr = new PermissionAuthorizationManager();
        var perm = (java.util.function.Function<String, org.aopalliance.intercept.MethodInvocation>) name ->
                (org.aopalliance.intercept.MethodInvocation) java.lang.reflect.Proxy.newProxyInstance(
                        org.aopalliance.intercept.MethodInvocation.class.getClassLoader(),
                        new Class<?>[] { org.aopalliance.intercept.MethodInvocation.class },
                        (proxy, method, args) -> switch (method.getName()) {
                            case "getMethod" -> Handlers.class.getMethod(name);
                            default -> null;
                        });
        org.springframework.security.core.Authentication anon = null;
        var posterAuth = new PrincipalAuthentication(poster, java.util.List.of("pwd"));
        var nobodyAuth = new PrincipalAuthentication(nobody, java.util.List.of());
        assertTrue(mgr.check(() -> anon, perm.apply("pub")).isGranted());
        assertThrows(PlatformException.Unauthorized.class, () -> mgr.check(() -> anon, perm.apply("perm")));
        assertThrows(PlatformException.Forbidden.class, () -> mgr.check(() -> nobodyAuth, perm.apply("perm")));
        assertTrue(mgr.check(() -> posterAuth, perm.apply("perm")).isGranted());
        assertThrows(PlatformException.Forbidden.class, () -> mgr.check(() -> posterAuth, perm.apply("none")));   // undeclared: fail closed
        var pc = PermissionAuthorizationManager.handlerPointcut();
        assertTrue(pc.matches(Handlers.class.getMethod("perm"), Handlers.class));
        assertFalse(pc.matches(Handlers.class.getMethod("helper"), Handlers.class));
        assertFalse(pc.matches(Handlers.class.getMethod("perm"), String.class));
    }
}
