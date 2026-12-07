package com.alphaxine.alphavyne.platform.secrets.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.http.HttpPort;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** vault:PATH#FIELD (KV v2). Address from VAULT_ADDR (or alphavyne.secrets.vault.address), token from VAULT_TOKEN, optional VAULT_NAMESPACE. Kubernetes/AppRole login is NOT implemented (A-241). Tested only against a local fake. */
@Component
public class VaultBackend implements SecretBackend {
    private final HttpPort http;
    private final EnvSource env;
    private final String address, mount;

    public VaultBackend(HttpPort http, EnvSource env, @Value("${alphavyne.secrets.vault.address:}") String address, @Value("${alphavyne.secrets.vault.mount:secret}") String mount) {
        this.http = http; this.env = env; this.address = address; this.mount = mount;
    }

    @Override public String scheme() { return "vault"; }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<String> fetch(String locator) throws IOException {
        int h = locator.indexOf('#');
        if (h <= 0 || h == locator.length() - 1 || locator.contains("..")) return Optional.empty();
        String path = locator.substring(0, h), field = locator.substring(h + 1);
        String addr = address.isBlank() ? env.get("VAULT_ADDR") : address, tok = env.get("VAULT_TOKEN");
        if (addr == null || addr.isBlank() || tok == null || tok.isBlank()) return Optional.empty();
        Map<String, String> hd = new LinkedHashMap<>();
        hd.put("X-Vault-Token", tok);
        String ns = env.get("VAULT_NAMESPACE");
        if (ns != null && !ns.isBlank()) hd.put("X-Vault-Namespace", ns);
        HttpPort.Response r = http.send("GET", addr.replaceAll("/+$", "") + "/v1/" + mount + "/data/" + path, hd, null);
        if (!r.ok()) return Optional.empty();
        Map<String, Object> data = (Map<String, Object>) ((Map<String, Object>) Json.parse(r.text())).get("data");
        Object inner = data == null ? null : data.get("data");
        Object v = inner instanceof Map<?, ?> m ? m.get(field) : null;
        return v == null ? Optional.empty() : Optional.of(String.valueOf(v));
    }
}
