package com.alphaxine.alphavyne.platform.secrets.internal;

import org.springframework.stereotype.Component;

/** The process environment; tests subclass it. */
@Component
public class EnvSource {
    public String get(String name) { return System.getenv(name); }
}
