package org.springframework.web.servlet.config.annotation;

public class CorsRegistry {
    public Reg addMapping(String p) { return new Reg(); }
    public static class Reg {
        public Reg allowedOrigins(String... o) { return this; }
        public Reg allowedMethods(String... o) { return this; }
        public Reg allowedHeaders(String... o) { return this; }
        public Reg exposedHeaders(String... o) { return this; }
    }
}
