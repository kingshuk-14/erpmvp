package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.lang.reflect.Method;
import java.util.function.Supplier;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RestController;

/**
 * Method-level authorisation for every REST handler. The declaration on the handler ({@code @RequirePermission},
 * {@code @RequireAuthenticated}, {@code @PublicEndpoint}) is evaluated by {@link AccessPolicy}, which fails closed for
 * undeclared handlers. Denials are thrown as {@link PlatformException} so the response keeps the {"errors":[...]}
 * contract and names the missing permission (401 when no authenticated principal, 403 when the permission is missing).
 */
@Component
public class PermissionAuthorizationManager implements AuthorizationManager<MethodInvocation> {

    /** Every handler method (mapping annotation) of a @RestController. */
    public static StaticMethodMatcherPointcut handlerPointcut() {
        return new StaticMethodMatcherPointcut() {
            @Override
            public boolean matches(Method method, Class<?> targetClass) {
                if (!targetClass.isAnnotationPresent(RestController.class)) return false;
                for (var a : method.getAnnotations()) if (a.annotationType().getSimpleName().endsWith("Mapping")) return true;
                return false;
            }
        };
    }

    @Override
    public AuthorizationDecision check(Supplier<Authentication> authentication, MethodInvocation invocation) {
        AccessPolicy.Requirement req = AccessPolicy.requirementOf(invocation.getMethod());
        Principal who = null;
        if (req.kind() != AccessPolicy.Kind.PUBLIC) {
            Authentication a = authentication.get();
            if (a instanceof PrincipalAuthentication pa && pa.isAuthenticated()) who = pa.principal();
        }
        AccessPolicy.enforce(req, who);
        return new AuthorizationDecision(true);
    }
}
