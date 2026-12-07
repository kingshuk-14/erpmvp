package com.alphaxine.alphavyne.platform.portability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.http.HttpPort;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import com.alphaxine.alphavyne.platform.secrets.internal.AwsSecretsManagerBackend;
import com.alphaxine.alphavyne.platform.secrets.internal.AzureKeyVaultBackend;
import com.alphaxine.alphavyne.platform.secrets.internal.EnvBackend;
import com.alphaxine.alphavyne.platform.secrets.internal.EnvSource;
import com.alphaxine.alphavyne.platform.secrets.internal.FileBackend;
import com.alphaxine.alphavyne.platform.secrets.internal.GcpSecretManagerBackend;
import com.alphaxine.alphavyne.platform.secrets.internal.SecretRefsService;
import com.alphaxine.alphavyne.platform.secrets.internal.VaultBackend;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Secret-reference resolution: env and file are exercised for real; the AWS, GCP, Azure and Vault adapters ONLY against local fake servers (request shape and response parsing). */
class SecretRefsTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-26T10:00:00Z"), ZoneOffset.UTC);
    static final HttpPort HTTP = HttpPort.jdk(Duration.ofSeconds(5));

    static EnvSource env(Map<String, String> m) { return new EnvSource() { @Override public String get(String n) { return m.get(n); } }; }

    static com.alphaxine.alphavyne.platform.secrets.internal.AwsCredentialChain chain(Map<String, String> m, String sts) {
        return new com.alphaxine.alphavyne.platform.secrets.internal.AwsCredentialChain(HTTP, env(m), CLOCK, sts);
    }

    @Test void irsaWebIdentityIsExchangedAtStsAndCached() throws Exception {
        Path tokenFile = Files.createTempFile("avb-wit", ".jwt");
        Files.writeString(tokenFile, "web.identity.token\n");
        try (FakeHttpServer f = new FakeHttpServer(q -> {
            if (!q.method().equals("POST") || !q.query().contains("Action=AssumeRoleWithWebIdentity") || !q.query().contains("WebIdentityToken=web.identity.token")
                    || !q.query().contains("RoleArn=arn%3Aaws%3Aiam%3A%3A123456789012%3Arole%2Favb")) return FakeHttpServer.Resp.status(400);
            return FakeHttpServer.Resp.ok("application/json", ("{\"AssumeRoleWithWebIdentityResponse\":{\"AssumeRoleWithWebIdentityResult\":{\"Credentials\":{\"AccessKeyId\":\"ASIA1\",\"SecretAccessKey\":\"sec1\",\"SessionToken\":\"tok1\",\"Expiration\":"
                    + (CLOCK.instant().getEpochSecond() + 3600) + "}}}}").getBytes());
        })) {
            var c = chain(Map.of("AWS_ROLE_ARN", "arn:aws:iam::123456789012:role/avb", "AWS_WEB_IDENTITY_TOKEN_FILE", tokenFile.toString(), "AWS_REGION", "eu-west-1"), f.url());
            var got = c.current();
            assertEquals("ASIA1", got.accessKey()); assertEquals("tok1", got.sessionToken());
            c.current(); c.current();
            assertEquals(1, f.requests.size(), "cached until shortly before expiry");
            assertEquals(null, chain(Map.of(), f.url()).current(), "no keys, no role: nothing");
            assertEquals("AK", chain(Map.of("AWS_ACCESS_KEY_ID", "AK", "AWS_SECRET_ACCESS_KEY", "SK", "AWS_ROLE_ARN", "x", "AWS_WEB_IDENTITY_TOKEN_FILE", "y"), f.url()).current().accessKey(), "env keys win");
        }
    }

    @Test void envAndFileReferences() throws Exception {
        Path dir = Files.createTempDirectory("avb-secrets");
        Files.writeString(dir.resolve("db-password"), "s3cret\n");
        Files.writeString(dir.resolve("empty"), "\n");
        Path outside = Files.createTempFile("avb-outside", ".txt");
        Files.writeString(outside, "outside");
        SecretRefs r = new SecretRefsService(List.of(new EnvBackend(env(Map.of("DB_PASS", "pw1", "BLANK", " "))), new FileBackend(dir.toString())));
        assertEquals("pw1", r.resolve("env:DB_PASS").orElseThrow());
        assertTrue(r.resolve("env:BLANK").isEmpty());
        assertTrue(r.resolve("env:MISSING").isEmpty());
        assertTrue(r.resolve("env:bad name").isEmpty());
        assertEquals("s3cret", r.resolve("file:db-password").orElseThrow(), "trailing newline of a mounted secret is dropped");
        assertTrue(r.resolve("file:empty").isEmpty());
        assertTrue(r.resolve("file:../" + outside.getFileName()).isEmpty(), "relative names cannot leave the secrets directory");
        assertTrue(r.resolve("file:nope").isEmpty());
        assertEquals("outside", r.resolve("file:" + outside).orElseThrow(), "absolute paths are operator configuration");
        assertTrue(r.resolve("literal-value").isEmpty());
        assertTrue(r.resolve("unknown:x").isEmpty());
        assertTrue(r.resolve(null).isEmpty());
        assertThrows(IllegalStateException.class, () -> r.require("env:MISSING"));
        assertFalse(SecretRefs.isReference("hunter2")); assertFalse(SecretRefs.isReference("env:")); assertTrue(SecretRefs.isReference("aws-sm:prod/db#password")); assertTrue(SecretRefs.isReference("vault:app/db#pw"));
    }

    @Test void awsSecretsManagerAdapterSignsAndReadsSecretStringOrJsonKey() throws Exception {
        try (FakeHttpServer f = new FakeHttpServer(q -> {
            if (!"secretsmanager.GetSecretValue".equals(q.headers().get("x-amz-target")) || !q.headers().get("authorization").contains("/us-east-1/secretsmanager/aws4_request")) return FakeHttpServer.Resp.status(400);
            String id = new String(q.body(), StandardCharsets.UTF_8);
            if (id.contains("prod/db")) return FakeHttpServer.Resp.ok("application/json", "{\"SecretString\":\"{\\\"password\\\":\\\"pw-9\\\",\\\"user\\\":\\\"u\\\"}\"}".getBytes());
            if (id.contains("plain")) return FakeHttpServer.Resp.ok("application/json", "{\"SecretString\":\"just-text\"}".getBytes());
            return FakeHttpServer.Resp.status(400);
        })) {
            var b = new AwsSecretsManagerBackend(HTTP, chain(Map.of("AWS_ACCESS_KEY_ID", "AK", "AWS_SECRET_ACCESS_KEY", "SK"), ""), CLOCK, "us-east-1", f.url());
            SecretRefs r = new SecretRefsService(List.of(b));
            assertEquals("pw-9", r.resolve("aws-sm:prod/db#password").orElseThrow());
            assertEquals("just-text", r.resolve("aws-sm:plain").orElseThrow());
            assertTrue(r.resolve("aws-sm:missing").isEmpty());
            assertTrue(r.resolve("aws-sm:prod/db#nokey").isEmpty());
            var noCreds = new SecretRefsService(List.of(new AwsSecretsManagerBackend(HTTP, chain(Map.of(), ""), CLOCK, "us-east-1", f.url())));
            int before = f.requests.size();
            assertTrue(noCreds.resolve("aws-sm:plain").isEmpty());
            assertEquals(before, f.requests.size(), "without credentials nothing is sent");
        }
    }

    @Test void gcpAdapterUsesEnvTokenOrMetadataServerAndDecodesPayload() throws Exception {
        try (FakeHttpServer f = new FakeHttpServer(q -> {
            if (q.path().startsWith("/computeMetadata/")) return "Google".equals(q.headers().get("metadata-flavor")) ? FakeHttpServer.Resp.ok("application/json", "{\"access_token\":\"meta-tok\",\"expires_in\":3600}".getBytes()) : FakeHttpServer.Resp.status(403);
            if (!"Bearer meta-tok".equals(q.headers().get("authorization")) && !"Bearer env-tok".equals(q.headers().get("authorization"))) return FakeHttpServer.Resp.status(401);
            if (q.path().equals("/v1/projects/p1/secrets/api-key/versions/latest:access")) return FakeHttpServer.Resp.ok("application/json", ("{\"payload\":{\"data\":\"" + Base64.getEncoder().encodeToString("gcp-value".getBytes()) + "\"}}").getBytes());
            return FakeHttpServer.Resp.status(404);
        })) {
            var viaMeta = new GcpSecretManagerBackend(HTTP, env(Map.of()), CLOCK, f.url(), f.url());
            assertEquals("gcp-value", new SecretRefsService(List.of(viaMeta)).resolve("gcp-sm:p1/api-key").orElseThrow());
            assertEquals("meta-tok", viaMeta.googleToken());
            var viaEnv = new GcpSecretManagerBackend(HTTP, env(Map.of("GCP_ACCESS_TOKEN", "env-tok")), CLOCK, f.url(), "http://127.0.0.1:1");
            assertEquals("gcp-value", new SecretRefsService(List.of(viaEnv)).resolve("gcp-sm:p1/api-key").orElseThrow());
            assertTrue(new SecretRefsService(List.of(viaEnv)).resolve("gcp-sm:p1/unknown").isEmpty());
        }
    }

    @Test void azureAdapterReadsKeyVaultValue() throws Exception {
        try (FakeHttpServer f = new FakeHttpServer(q -> {
            if (q.path().startsWith("/metadata/identity")) return "true".equals(q.headers().get("metadata")) ? FakeHttpServer.Resp.ok("application/json", "{\"access_token\":\"az-tok\",\"expires_in\":\"3600\"}".getBytes()) : FakeHttpServer.Resp.status(400);
            if (!"Bearer az-tok".equals(q.headers().get("authorization")) || !q.query().contains("api-version=7.4")) return FakeHttpServer.Resp.status(401);
            return q.path().equals("/secrets/db-pass") ? FakeHttpServer.Resp.ok("application/json", "{\"value\":\"az-value\"}".getBytes()) : FakeHttpServer.Resp.status(404);
        })) {
            SecretRefs r = new SecretRefsService(List.of(new AzureKeyVaultBackend(HTTP, env(Map.of()), CLOCK, f.url(), f.url())));
            assertEquals("az-value", r.resolve("azure-kv:myvault/db-pass").orElseThrow());
            assertTrue(r.resolve("azure-kv:myvault/other").isEmpty());
            assertTrue(r.resolve("azure-kv:x/y").isEmpty(), "vault names are validated (3-24 characters)");
        }
    }

    @Test void vaultAdapterReadsKvV2Field() throws Exception {
        try (FakeHttpServer f = new FakeHttpServer(q -> {
            if (!"vt".equals(q.headers().get("x-vault-token"))) return FakeHttpServer.Resp.status(403);
            return q.path().equals("/v1/secret/data/app/db") ? FakeHttpServer.Resp.ok("application/json", "{\"data\":{\"data\":{\"pw\":\"vault-value\"},\"metadata\":{}}}".getBytes()) : FakeHttpServer.Resp.status(404);
        })) {
            SecretRefs r = new SecretRefsService(List.of(new VaultBackend(HTTP, env(Map.of("VAULT_ADDR", f.url(), "VAULT_TOKEN", "vt")), "", "secret")));
            assertEquals("vault-value", r.resolve("vault:app/db#pw").orElseThrow());
            assertTrue(r.resolve("vault:app/db#nofield").isEmpty());
            assertTrue(r.resolve("vault:app/../db#pw").isEmpty());
            assertTrue(new SecretRefsService(List.of(new VaultBackend(HTTP, env(Map.of()), "", "secret"))).resolve("vault:app/db#pw").isEmpty());
        }
    }
}
