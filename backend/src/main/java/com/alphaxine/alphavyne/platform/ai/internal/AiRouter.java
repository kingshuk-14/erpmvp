package com.alphaxine.alphavyne.platform.ai.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Chooses the provider for a use case. DEFAULT-DENY: an external provider is used only if an administrator created it, enabled it and gave it at
 * least one data class. Otherwise the call fails before anything is built or sent. Built-in providers (the local stub) never leave the process.
 */
@Component
public class AiRouter {
    public record Resolved(String providerId, AiProvider provider, AiStore.Provider cfg) {
        public boolean external() { return cfg != null; }
    }

    private final AiStore store;
    private final Map<String, AiProvider> builtin = new LinkedHashMap<>();
    private final ConfigApi config;
    private final HttpTransport transport;
    private final SecretResolver secrets;
    private final Clock clock;

    public AiRouter(AiStore store, List<AiProvider> builtin, ConfigApi config, HttpTransport transport, SecretResolver secrets, Clock clock) {
        this.store = store;
        for (AiProvider p : builtin) this.builtin.put(p.id(), p);
        this.config = config;
        this.transport = transport;
        this.secrets = secrets;
        this.clock = clock;
    }

    public Resolved resolve(String useCase) {
        String routed = store.routes().get(useCase);
        final String id = routed != null ? routed : config.string("ai.provider", "*");
        AiProvider local = builtin.get(id);
        if (local != null) return new Resolved(id, local, null);
        AiStore.Provider cfg = store.provider(id).orElseThrow(() -> new PlatformException.Conflict("AI provider '" + id + "' is not available; check AI settings. Nothing was sent."));
        if (!cfg.enabled() || cfg.dataClasses().isEmpty()) {
            throw new PlatformException.Conflict("AI provider '" + id + "' is not enabled. An administrator must enable it and choose the data classes it may receive "
                    + "(Admin Console, AI settings). Nothing was sent.");
        }
        return new Resolved(id, Adapters.create(cfg, transport, secrets, clock), cfg);
    }
}
