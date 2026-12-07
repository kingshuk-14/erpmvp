package com.alphaxine.alphavyne.platform.secrets.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.http.HttpPort;
import java.io.IOException;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * azure-kv:VAULT/SECRET[/VERSION] (VAULT is the vault name; the host is VAULT.vault.azure.net unless alphavyne.secrets.azure.endpoint is set).
 * Bearer token from AZURE_KEYVAULT_TOKEN or the managed-identity endpoint (IMDS). Tested only against a local fake server.
 */
@Component
public class AzureKeyVaultBackend implements SecretBackend {
    private final HttpPort http;
    private final EnvSource env;
    private final Clock clock;
    private final String endpoint, imds;
    private final TokenCache cache = new TokenCache();

    public AzureKeyVaultBackend(HttpPort http, EnvSource env, Clock clock, @Value("${alphavyne.secrets.azure.endpoint:}") String endpoint,
                                @Value("${alphavyne.secrets.azure.imds-url:http://169.254.169.254}") String imds) {
        this.http = http; this.env = env; this.clock = clock; this.endpoint = endpoint.replaceAll("/+$", ""); this.imds = imds.replaceAll("/+$", "");
    }

    @Override public String scheme() { return "azure-kv"; }

    private String token() {
        String fixed = env.get("AZURE_KEYVAULT_TOKEN");
        if (fixed != null && !fixed.isBlank()) return fixed;
        return cache.get(() -> {
            try {
                HttpPort.Response r = http.send("GET", imds + "/metadata/identity/oauth2/token?api-version=2018-02-01&resource=https%3A%2F%2Fvault.azure.net", Map.of("Metadata", "true"), null);
                if (!r.ok()) return null;
                @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) Json.parse(r.text());
                return new TokenCache.Token((String) m.get("access_token"), clock.instant().plusSeconds(Long.parseLong(String.valueOf(m.getOrDefault("expires_in", "300")))));
            } catch (IOException | RuntimeException e) { return null; }
        }, clock.instant());
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<String> fetch(String locator) throws IOException {
        String[] p = locator.split("/");
        if (p.length < 2 || p.length > 3 || !p[0].matches("[A-Za-z0-9-]{3,24}") || !p[1].matches("[A-Za-z0-9-]{1,127}")) return Optional.empty();
        String tok = token();
        if (tok == null) return Optional.empty();
        String base = endpoint.isEmpty() ? "https://" + p[0] + ".vault.azure.net" : endpoint;
        HttpPort.Response r = http.send("GET", base + "/secrets/" + p[1] + (p.length == 3 ? "/" + p[2] : "") + "?api-version=7.4", Map.of("Authorization", "Bearer " + tok), null);
        if (!r.ok()) return Optional.empty();
        Object v = ((Map<String, Object>) Json.parse(r.text())).get("value");
        return v instanceof String s && !s.isEmpty() ? Optional.of(s) : Optional.empty();
    }
}
