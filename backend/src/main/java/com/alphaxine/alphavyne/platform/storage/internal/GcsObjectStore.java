package com.alphaxine.alphavyne.platform.storage.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.http.AwsSigner;
import com.alphaxine.alphavyne.platform.common.http.HttpPort;
import com.alphaxine.alphavyne.platform.storage.api.ObjectKeys;
import com.alphaxine.alphavyne.platform.storage.api.ObjectStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/** Google Cloud Storage JSON API with a bearer token (service-account token from a secret reference, or the metadata server under GKE Workload Identity). */
public class GcsObjectStore implements ObjectStore {
    private final HttpPort http;
    private final String bucket, endpoint;
    private final Supplier<String> token;

    public GcsObjectStore(HttpPort http, String bucket, String endpoint, Supplier<String> token) {
        this.http = http; this.bucket = bucket; this.token = token;
        this.endpoint = endpoint == null || endpoint.isBlank() ? "https://storage.googleapis.com" : endpoint.replaceAll("/+$", "");
    }

    @Override public String backend() { return "gcs"; }

    private Map<String, String> auth(String contentType) throws IOException {
        String t = token.get();
        if (t == null || t.isBlank()) throw new IOException("GCS access token cannot be obtained (check the secret reference or workload identity)");
        return contentType == null ? Map.of("Authorization", "Bearer " + t) : Map.of("Authorization", "Bearer " + t, "Content-Type", contentType);
    }

    private String objectUrl(String key) { return endpoint + "/storage/v1/b/" + bucket + "/o/" + AwsSigner.encode(ObjectKeys.check(key), false); }

    @Override
    public void put(String key, byte[] data, String contentType) throws IOException {
        String url = endpoint + "/upload/storage/v1/b/" + bucket + "/o?uploadType=media&name=" + AwsSigner.encode(ObjectKeys.check(key), false);
        HttpPort.Response r = http.send("POST", url, auth(contentType == null ? "application/octet-stream" : contentType), data);
        if (!r.ok()) throw new IOException("GCS put failed: HTTP " + r.status());
    }

    @Override
    public Optional<byte[]> get(String key) throws IOException {
        HttpPort.Response r = http.send("GET", objectUrl(key) + "?alt=media", auth(null), null);
        if (r.status() == 404) return Optional.empty();
        if (!r.ok()) throw new IOException("GCS get failed: HTTP " + r.status());
        return Optional.of(r.body());
    }

    @Override
    public boolean exists(String key) throws IOException {
        HttpPort.Response r = http.send("GET", objectUrl(key) + "?fields=name", auth(null), null);
        if (r.status() == 404) return false;
        if (!r.ok()) throw new IOException("GCS stat failed: HTTP " + r.status());
        return true;
    }

    @Override
    public boolean delete(String key) throws IOException {
        HttpPort.Response r = http.send("DELETE", objectUrl(key), auth(null), null);
        if (r.status() == 404) return false;
        if (!r.ok()) throw new IOException("GCS delete failed: HTTP " + r.status());
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<String> list(String prefix, int limit) throws IOException {
        HttpPort.Response r = http.send("GET", endpoint + "/storage/v1/b/" + bucket + "/o?maxResults=" + Math.min(1000, Math.max(1, limit)) + "&prefix=" + AwsSigner.encode(ObjectKeys.checkPrefix(prefix), false), auth(null), null);
        if (!r.ok()) throw new IOException("GCS list failed: HTTP " + r.status());
        List<String> out = new ArrayList<>();
        Object items = Json.parseObject(r.text()).get("items");
        if (items instanceof List<?> l) for (Object o : l) out.add((String) ((Map<String, Object>) o).get("name"));
        out.sort(String::compareTo);
        return out;
    }
}
