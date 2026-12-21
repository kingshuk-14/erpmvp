package org.springframework.aop.support;
public abstract class StaticMethodMatcherPointcut implements org.springframework.aop.Pointcut {
    public abstract boolean matches(java.lang.reflect.Method method, Class<?> targetClass);
}
