package com.alphaxine.alphavyne.platform.secrets.internal;

import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Dispatches a reference to its scheme's backend. Failures are logged WITHOUT the reference's value and resolve to empty (fail closed). */
@Service
public class SecretRefsService implements SecretRefs {
    private static final Logger log = LoggerFactory.getLogger(SecretRefsService.class);
    private final Map<String, SecretBackend> byScheme = new HashMap<>();

    public SecretRefsService(List<SecretBackend> backends) { for (SecretBackend b : backends) byScheme.put(b.scheme(), b); }

    @Override
    public Optional<String> resolve(String ref) {
        if (ref == null || ref.isBlank()) return Optional.empty();
        int c = ref.indexOf(':');
        if (c <= 0) return Optional.empty();
        SecretBackend b = byScheme.get(ref.substring(0, c));
        if (b == null) return Optional.empty();
        try { return b.fetch(ref.substring(c + 1)); }
        catch (IOException | RuntimeException e) { log.warn("Secret reference '{}' could not be resolved: {}", ref, e.getClass().getSimpleName()); return Optional.empty(); }
    }
}
