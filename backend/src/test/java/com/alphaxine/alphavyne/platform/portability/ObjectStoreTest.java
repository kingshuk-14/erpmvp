package com.alphaxine.alphavyne.platform.portability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.http.AwsSigner;
import com.alphaxine.alphavyne.platform.common.http.HttpPort;
import com.alphaxine.alphavyne.platform.secrets.internal.EnvBackend;
import com.alphaxine.alphavyne.platform.secrets.internal.EnvSource;
import com.alphaxine.alphavyne.platform.secrets.internal.SecretRefsService;
import com.alphaxine.alphavyne.platform.storage.api.ObjectStore;
import com.alphaxine.alphavyne.platform.storage.internal.GcsObjectStore;
import com.alphaxine.alphavyne.platform.storage.internal.LocalDiskObjectStore;
import com.alphaxine.alphavyne.platform.storage.internal.ObjectStoreConfig;
import com.alphaxine.alphavyne.platform.storage.internal.S3ObjectStore;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** Object-store SPI: one contract run against the local-disk backend, the S3 backend (fake S3/MinIO server that VERIFIES the SigV4 signature) and the GCS backend (fake JSON API). No real cloud was contacted. */
class ObjectStoreTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-26T10:00:00Z"), ZoneOffset.UTC);
    static final HttpPort HTTP = HttpPort.jdk(Duration.ofSeconds(5));
    static final com.alphaxine.alphavyne.platform.secrets.api.AwsCredentials NO_AWS = () -> null;
    static final String AK = "AKIDEXAMPLE", SK = "secret/key+with=chars";

    /** The published AWS SigV4 test vector "get-vanilla" (docs.aws.amazon.com, sigv4-test-suite). */
    @Test void signerMatchesAwsPublishedTestVector() {
        Map<String, String> h = AwsSigner.sign("GET", "example.amazonaws.com", "/", "", new byte[0], "us-east-1", "service", "AKIDEXAMPLE", "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY", null,
                Instant.parse("2015-08-30T12:36:00Z"), null, false);
        assertEquals("AWS4-HMAC-SHA256 Credential=AKIDEXAMPLE/20150830/us-east-1/service/aws4_request, SignedHeaders=host;x-amz-date, Signature=5fa00fa31553b73ebf1942676e86291e8372ff2a2260956d9b8aae1d763fbf31",
                h.get("Authorization"));
    }

    @Test void keysAreValidatedAndCannotEscapeTheRoot() throws Exception {
        Path root = Files.createTempDirectory("avb-store");
        ObjectStore s = new LocalDiskObjectStore(root);
        for (String bad : new String[] {"../x", "a/../b", "/abs", "a//b", "", ".hidden", "a b", "x".repeat(600)})
            assertThrows(IllegalArgumentException.class, () -> s.put(bad, new byte[1], null), "rejected: " + bad);
    }

    void contract(ObjectStore s) throws Exception {
        byte[] data = "hello € object".getBytes(StandardCharsets.UTF_8);
        assertFalse(s.exists("docs/a/one.txt"));
        assertTrue(s.get("docs/a/one.txt").isEmpty());
        s.put("docs/a/one.txt", data, "text/plain");
        s.put("docs/a/two=2.bin", new byte[] {1, 2, 3}, null);
        s.put("other/three.txt", new byte[0].length == 0 ? new byte[] {9} : null, null);
        assertTrue(s.exists("docs/a/one.txt"));
        assertEquals(new String(data, StandardCharsets.UTF_8), new String(s.get("docs/a/one.txt").orElseThrow(), StandardCharsets.UTF_8));
        assertEquals(List.of("docs/a/one.txt", "docs/a/two=2.bin"), s.list("docs/", 10));
        assertEquals(List.of("docs/a/one.txt"), s.list("docs/a/one", 10));
        assertEquals(3, s.list("", 10).size());
        s.put("docs/a/one.txt", new byte[] {7}, null);
        assertEquals(1, s.get("docs/a/one.txt").orElseThrow().length, "overwrite");
        assertTrue(s.delete("docs/a/one.txt"));
        assertFalse(s.delete("docs/a/one.txt"));
        assertFalse(s.exists("docs/a/one.txt"));
    }

    @Test void localDiskBackendHonoursTheContract() throws Exception { contract(new LocalDiskObjectStore(Files.createTempDirectory("avb-store"))); }

    /** A fake S3 that recomputes the SigV4 signature from the request it received, and the payload hash from the body. */
    static FakeHttpServer fakeS3(String bucket, boolean pathStyle) throws Exception {
        FakeHttpServer[] self = new FakeHttpServer[1];
        self[0] = new FakeHttpServer(r -> {
            String auth = r.headers().get("authorization");
            String amzDate = r.headers().get("x-amz-date"), sha = r.headers().get("x-amz-content-sha256");
            if (auth == null || !sha.equals(AwsSigner.hex(AwsSigner.sha256(r.body())))) return FakeHttpServer.Resp.status(400);
            Map<String, String> extra = new TreeMap<>();
            if (r.headers().containsKey("content-type") && r.body().length > 0) extra.put("content-type", r.headers().get("content-type"));
            String path = r.path();
            Map<String, String> expect = AwsSigner.sign(r.method(), r.headers().get("host"), path, r.query() == null ? "" : r.query(), r.body(), "eu-west-1", "s3", AK, SK, null, Instant.parse(
                    amzDate.substring(0, 4) + "-" + amzDate.substring(4, 6) + "-" + amzDate.substring(6, 8) + "T" + amzDate.substring(9, 11) + ":" + amzDate.substring(11, 13) + ":" + amzDate.substring(13, 15) + "Z"), extra, true);
            if (!expect.get("Authorization").equals(auth)) return FakeHttpServer.Resp.status(403);
            String p = path.startsWith("/" + bucket) ? path.substring(("/" + bucket).length()) : path;
            String key = URLDecoder.decode(p.startsWith("/") ? p.substring(1) : p, StandardCharsets.UTF_8);
            switch (r.method()) {
                case "PUT": self[0].objects.put(key, r.body()); return FakeHttpServer.Resp.ok("text/plain", new byte[0]);
                case "GET":
                    if (r.query() != null && r.query().contains("list-type=2")) {
                        String prefix = URLDecoder.decode(r.query().replaceAll(".*prefix=([^&]*).*", "$1"), StandardCharsets.UTF_8);
                        StringBuilder xml = new StringBuilder("<ListBucketResult>");
                        self[0].objects.keySet().stream().filter(k -> k.startsWith(prefix)).sorted().forEach(k -> xml.append("<Contents><Key>").append(k).append("</Key></Contents>"));
                        return FakeHttpServer.Resp.ok("application/xml", xml.append("</ListBucketResult>").toString().getBytes(StandardCharsets.UTF_8));
                    }
                    return self[0].objects.containsKey(key) ? FakeHttpServer.Resp.ok("application/octet-stream", self[0].objects.get(key)) : FakeHttpServer.Resp.status(404);
                case "HEAD": return self[0].objects.containsKey(key) ? FakeHttpServer.Resp.ok("text/plain", new byte[0]) : FakeHttpServer.Resp.status(404);
                case "DELETE": self[0].objects.remove(key); return FakeHttpServer.Resp.status(204);
                default: return FakeHttpServer.Resp.status(405);
            }
        });
        return self[0];
    }

    @Test void s3BackendSignsEveryRequestAndHonoursTheContract() throws Exception {
        try (FakeHttpServer f = fakeS3("avb-bucket", true)) {
            S3ObjectStore s = new S3ObjectStore(HTTP, CLOCK, "avb-bucket", "eu-west-1", f.url(), true, () -> new S3ObjectStore.Creds(AK, SK, null));
            contract(s);
            assertTrue(f.requests.stream().allMatch(r -> r.headers().get("authorization").startsWith("AWS4-HMAC-SHA256 Credential=" + AK + "/20261126/eu-west-1/s3/aws4_request")));
            assertTrue(f.requests.stream().anyMatch(r -> r.path().equals("/avb-bucket/docs/a/two%3D2.bin")), "path-style addressing, key percent-encoded");
        }
    }

    @Test void s3WithWrongSecretIsRefusedByTheServer() throws Exception {
        try (FakeHttpServer f = fakeS3("avb-bucket", true)) {
            S3ObjectStore s = new S3ObjectStore(HTTP, CLOCK, "avb-bucket", "eu-west-1", f.url(), true, () -> new S3ObjectStore.Creds(AK, "wrong", null));
            assertThrows(java.io.IOException.class, () -> s.put("a/b", new byte[] {1}, null));
            S3ObjectStore none = new S3ObjectStore(HTTP, CLOCK, "avb-bucket", "eu-west-1", f.url(), true, () -> new S3ObjectStore.Creds(null, null, null));
            assertThrows(java.io.IOException.class, () -> none.get("a/b"), "unresolvable credentials fail closed without sending anything");
            assertEquals(1, f.requests.size());
        }
    }

    @Test void gcsBackendUsesTheBearerTokenAndHonoursTheContract() throws Exception {
        FakeHttpServer[] self = new FakeHttpServer[1];
        self[0] = new FakeHttpServer(r -> {
            if (!"Bearer tok-1".equals(r.headers().get("authorization"))) return FakeHttpServer.Resp.status(401);
            String path = r.path();
            if (path.startsWith("/upload/storage/v1/b/bkt/o")) {
                String name = URLDecoder.decode(r.query().replaceAll(".*name=([^&]*).*", "$1"), StandardCharsets.UTF_8);
                self[0].objects.put(name, r.body());
                return FakeHttpServer.Resp.ok("application/json", "{}".getBytes());
            }
            if (path.equals("/storage/v1/b/bkt/o")) {
                String prefix = URLDecoder.decode(r.query().replaceAll(".*prefix=([^&]*).*", "$1"), StandardCharsets.UTF_8);
                StringBuilder j = new StringBuilder("{\"items\":[");
                boolean first = true;
                for (String k : new java.util.TreeSet<>(self[0].objects.keySet())) if (k.startsWith(prefix)) { j.append(first ? "" : ",").append("{\"name\":\"").append(k).append("\"}"); first = false; }
                return FakeHttpServer.Resp.ok("application/json", j.append("]}").toString().getBytes());
            }
            String key = URLDecoder.decode(path.substring("/storage/v1/b/bkt/o/".length()), StandardCharsets.UTF_8);
            boolean has = self[0].objects.containsKey(key);
            return switch (r.method()) {
                case "GET" -> !has ? FakeHttpServer.Resp.status(404) : FakeHttpServer.Resp.ok("application/octet-stream", r.query().contains("alt=media") ? self[0].objects.get(key) : "{\"name\":\"x\"}".getBytes());
                case "DELETE" -> { self[0].objects.remove(key); yield has ? FakeHttpServer.Resp.status(204) : FakeHttpServer.Resp.status(404); }
                default -> FakeHttpServer.Resp.status(405);
            };
        });
        try (FakeHttpServer f = self[0]) {
            contract(new GcsObjectStore(HTTP, "bkt", f.url(), () -> "tok-1"));
            assertThrows(java.io.IOException.class, () -> new GcsObjectStore(HTTP, "bkt", f.url(), () -> "bad").put("a/b", new byte[1], null));
            assertThrows(java.io.IOException.class, () -> new GcsObjectStore(HTTP, "bkt", f.url(), () -> null).get("a/b"), "no token: fail closed");
        }
    }

    @Test void configSelectsTheBackendAndRefusesLiteralCredentials() throws Exception {
        ObjectStoreConfig c = new ObjectStoreConfig();
        EnvSource env = new EnvSource() { @Override public String get(String n) { return Map.of("AK", AK, "SK", SK).get(n); } };
        var secrets = new SecretRefsService(List.of(new EnvBackend(env)));
        Path dir = Files.createTempDirectory("avb-cfg");
        assertEquals("local", c.objectStore(HTTP, CLOCK, secrets, () -> null, NO_AWS, "local", dir.toString(), "", "r", "", false, "env:AK", "env:SK", "", "", "", "").backend());
        assertEquals("s3", c.objectStore(HTTP, CLOCK, secrets, () -> null, NO_AWS, "S3", dir.toString(), "b", "r", "http://minio:9000", true, "env:AK", "env:SK", "", "", "", "").backend());
        assertEquals("gcs", c.objectStore(HTTP, CLOCK, secrets, () -> "t", NO_AWS, "gcs", dir.toString(), "", "r", "", false, "env:AK", "env:SK", "", "b", "", "").backend());
        assertThrows(IllegalStateException.class, () -> c.objectStore(HTTP, CLOCK, secrets, () -> null, NO_AWS, "s3", dir.toString(), "b", "r", "", false, "AKIAliteral", "env:SK", "", "", "", ""));
        assertThrows(IllegalStateException.class, () -> c.objectStore(HTTP, CLOCK, secrets, () -> null, NO_AWS, "s3", dir.toString(), "", "r", "", false, "env:AK", "env:SK", "", "", "", ""));
        assertThrows(IllegalStateException.class, () -> c.objectStore(HTTP, CLOCK, secrets, () -> null, NO_AWS, "ftp", dir.toString(), "", "r", "", false, "env:AK", "env:SK", "", "", "", ""));
    }
}
