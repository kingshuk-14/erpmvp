package org.springframework.web.servlet.config.annotation;

public interface WebMvcConfigurer {
    default void addCorsMappings(CorsRegistry registry) {}
    default void addInterceptors(InterceptorRegistry registry) {}
}
