package com.alphaxine.alphavyne.platform.secrets.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.http.HttpPort;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * gcp-sm:PROJECT/SECRET[/VERSION]. Bearer token from GCP_ACCESS_TOKEN or, on GKE/GCE, the metadata server (Workload Identity).
 * Tested only against a local fake server.
 */
@Component
public class GcpSecretManagerBackend implements SecretBackend, com.alphaxine.alphavyne.platform.secrets.api.AccessTokens {
    private final HttpPort http;
    private final EnvSource env;
    private final Clock clock;
    private final String endpoint, metadata;
    private final TokenCache cache = new TokenCache();

    public GcpSecretManagerBackend(HttpPort http, EnvSource env, Clock clock, @Value("${alphavyne.secrets.gcp.endpoint:https://secretmanager.googleapis.com}") String endpoint,
                                   @Value("${alphavyne.secrets.gcp.metadata-url:http://metadata.google.internal}") String metadata) {
        this.http = http; this.env = env; this.clock = clock; this.endpoint = endpoint.replaceAll("/+$", ""); this.metadata = metadata.replaceAll("/+$", "");
    }

    @Override public String scheme() { return "gcp-sm"; }

    /** Shared with the GCS object store: a token for Google APIs. */
    @Override public String googleToken() { return token(); }

    public String token() {
        String fixed = env.get("GCP_ACCESS_TOKEN");
        if (fixed != null && !fixed.isBlank()) return fixed;
        return cache.get(() -> {
            try {
                HttpPort.Response r = http.send("GET", metadata + "/computeMetadata/v1/instance/service-accounts/default/token", Map.of("Metadata-Flavor", "Google"), null);
                if (!r.ok()) return null;
                @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) Json.parse(r.text());
                return new TokenCache.Token((String) m.get("access_token"), clock.instant().plusSeconds(((Number) m.getOrDefault("expires_in", 300L)).longValue()));
            } catch (IOException e) { return null; }
        }, clock.instant());
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<String> fetch(String locator) throws IOException {
        String[] p = locator.split("/");
        if (p.length < 2 || p.length > 3) return Optional.empty();
        String tok = token();
        if (tok == null) return Optional.empty();
        String url = endpoint + "/v1/projects/" + p[0] + "/secrets/" + p[1] + "/versions/" + (p.length == 3 ? p[2] : "latest") + ":access";
        HttpPort.Response r = http.send("GET", url, Map.of("Authorization", "Bearer " + tok), null);
        if (!r.ok()) return Optional.empty();
        Map<String, Object> payload = (Map<String, Object>) ((Map<String, Object>) Json.parse(r.text())).get("payload");
        if (payload == null || payload.get("data") == null) return Optional.empty();
        return Optional.of(new String(Base64.getDecoder().decode((String) payload.get("data")), StandardCharsets.UTF_8));
    }
}
