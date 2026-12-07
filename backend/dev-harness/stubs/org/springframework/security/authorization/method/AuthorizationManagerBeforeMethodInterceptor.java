package org.springframework.security.authorization.method;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.Pointcut;
import org.springframework.security.authorization.AuthorizationManager;
/** STUB: records pointcut and manager; the harness server calls the manager the way the proxy would. */
public final class AuthorizationManagerBeforeMethodInterceptor {
    public final Pointcut pointcut; public final AuthorizationManager<MethodInvocation> manager;
    public AuthorizationManagerBeforeMethodInterceptor(Pointcut p, AuthorizationManager<MethodInvocation> m) { pointcut = p; manager = m; }
}
