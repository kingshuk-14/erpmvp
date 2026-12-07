package com.alphaxine.alphavyne.platform.storage.internal;

import com.alphaxine.alphavyne.platform.common.http.AwsSigner;
import com.alphaxine.alphavyne.platform.common.http.HttpPort;
import com.alphaxine.alphavyne.platform.storage.api.ObjectKeys;
import com.alphaxine.alphavyne.platform.storage.api.ObjectStore;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * S3 REST API with Signature V4 over plain HTTPS: AWS S3 and any S3-compatible service (MinIO, Ceph RGW, Cloudflare R2, ...). Path-style addressing
 * when a custom endpoint is given (MinIO), virtual-hosted style on AWS. Credentials come from secret references resolved on every call, so rotation needs no restart.
 * Not implemented: IAM-role/IRSA credentials, multipart upload (objects are limited to what fits in memory, see alphavyne.storage.max-bytes), SSE-KMS headers.
 */
public class S3ObjectStore implements ObjectStore {
    public record Creds(String accessKey, String secretKey, String sessionToken) {}

    private final HttpPort http;
    private final Clock clock;
    private final String bucket, region, endpoint;
    private final boolean pathStyle;
    private final Supplier<Creds> creds;

    public S3ObjectStore(HttpPort http, Clock clock, String bucket, String region, String endpoint, boolean pathStyle, Supplier<Creds> creds) {
        this.http = http; this.clock = clock; this.bucket = bucket; this.region = region; this.creds = creds; this.pathStyle = pathStyle || !(endpoint == null || endpoint.isBlank());
        this.endpoint = endpoint == null || endpoint.isBlank() ? "https://s3." + region + ".amazonaws.com" : endpoint.replaceAll("/+$", "");
    }

    @Override public String backend() { return "s3"; }

    private HttpPort.Response call(String method, String key, String query, byte[] body, String contentType) throws IOException {
        Creds c = creds.get();
        if (c == null || c.accessKey() == null || c.secretKey() == null) throw new IOException("S3 credentials cannot be resolved (check the secret references)");
        URI base = URI.create(endpoint);
        String host = base.getAuthority(), path, url;
        String encKey = key == null ? "" : AwsSigner.encode(key, true);
        if (pathStyle) { path = "/" + bucket + (key == null ? "/" : "/" + encKey); url = endpoint + path; }
        else { host = bucket + "." + host; path = key == null ? "/" : "/" + encKey; url = base.getScheme() + "://" + host + path; }
        Map<String, String> extra = contentType == null ? null : Map.of("content-type", contentType);
        Map<String, String> h = new LinkedHashMap<>(AwsSigner.sign(method, host, path, query, body, region, "s3", c.accessKey(), c.secretKey(), c.sessionToken(), clock.instant(), extra, true));
        if (extra != null) h.putAll(extra);
        return http.send(method, query == null || query.isEmpty() ? url : url + "?" + query, h, body);
    }

    @Override
    public void put(String key, byte[] data, String contentType) throws IOException {
        HttpPort.Response r = call("PUT", ObjectKeys.check(key), null, data, contentType == null ? "application/octet-stream" : contentType);
        if (!r.ok()) throw new IOException("S3 put failed: HTTP " + r.status());
    }

    @Override
    public Optional<byte[]> get(String key) throws IOException {
        HttpPort.Response r = call("GET", ObjectKeys.check(key), null, null, null);
        if (r.status() == 404) return Optional.empty();
        if (!r.ok()) throw new IOException("S3 get failed: HTTP " + r.status());
        return Optional.of(r.body());
    }

    @Override
    public boolean exists(String key) throws IOException {
        HttpPort.Response r = call("HEAD", ObjectKeys.check(key), null, null, null);
        if (r.status() == 404) return false;
        if (!r.ok()) throw new IOException("S3 head failed: HTTP " + r.status());
        return true;
    }

    @Override
    public boolean delete(String key) throws IOException {
        boolean was = exists(key);
        HttpPort.Response r = call("DELETE", key, null, null, null);
        if (!r.ok() && r.status() != 404) throw new IOException("S3 delete failed: HTTP " + r.status());
        return was;
    }

    private static final Pattern KEY = Pattern.compile("<Key>([^<]*)</Key>");

    @Override
    public List<String> list(String prefix, int limit) throws IOException {
        String q = "list-type=2&max-keys=" + Math.min(1000, Math.max(1, limit)) + "&prefix=" + AwsSigner.encode(ObjectKeys.checkPrefix(prefix), false);
        HttpPort.Response r = call("GET", null, q, null, null);
        if (!r.ok()) throw new IOException("S3 list failed: HTTP " + r.status());
        List<String> out = new ArrayList<>();
        Matcher m = KEY.matcher(r.text());
        while (m.find()) out.add(m.group(1).replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">"));
        out.sort(String::compareTo);
        return out.size() > limit ? out.subList(0, Math.max(1, limit)) : out;
    }
}
