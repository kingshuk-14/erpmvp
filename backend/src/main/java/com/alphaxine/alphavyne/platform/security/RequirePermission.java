package com.alphaxine.alphavyne.platform.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Every REST endpoint declares exactly one of this, {@link RequireAuthenticated} or {@link PublicEndpoint}. */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface RequirePermission {
    /** A {@code module.object.action} code declared in a {@link PermissionProvider}. */
    String value();
}
