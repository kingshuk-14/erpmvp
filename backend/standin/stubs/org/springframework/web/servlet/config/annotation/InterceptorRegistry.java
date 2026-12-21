package org.springframework.web.servlet.config.annotation;

import org.springframework.web.servlet.HandlerInterceptor;
import java.util.*;

public class InterceptorRegistry {
    public final List<HandlerInterceptor> interceptors = new ArrayList<>();
    public Reg addInterceptor(HandlerInterceptor i) { interceptors.add(i); return new Reg(); }
    public static class Reg { public Reg addPathPatterns(String... p) { return this; } }
}
