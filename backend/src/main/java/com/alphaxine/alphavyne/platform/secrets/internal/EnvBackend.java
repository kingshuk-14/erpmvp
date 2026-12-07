package com.alphaxine.alphavyne.platform.secrets.internal;

import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class EnvBackend implements SecretBackend {
    private final EnvSource env;

    public EnvBackend(EnvSource env) { this.env = env; }

    @Override public String scheme() { return "env"; }

    @Override public Optional<String> fetch(String name) {
        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) return Optional.empty();
        String v = env.get(name);
        return v == null || v.isBlank() ? Optional.empty() : Optional.of(v);
    }
}
