package org.springframework.security.config.annotation.method.configuration;
import java.lang.annotation.*;
@Retention(RetentionPolicy.RUNTIME) @Target(ElementType.TYPE)
public @interface EnableMethodSecurity { boolean prePostEnabled() default true; }
