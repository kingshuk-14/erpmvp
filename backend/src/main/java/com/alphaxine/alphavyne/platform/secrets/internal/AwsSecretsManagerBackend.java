package com.alphaxine.alphavyne.platform.secrets.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.http.AwsSigner;
import com.alphaxine.alphavyne.platform.common.http.HttpPort;
import com.alphaxine.alphavyne.platform.secrets.api.AwsCredentials;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * aws-sm:SECRET_ID[#jsonKey]. Credentials from {@link AwsCredentials} (environment keys, or EKS IRSA web identity). ECS/EC2 instance-profile roles are NOT implemented (A-241).
 * Tested only against a local fake server.
 */
@Component
public class AwsSecretsManagerBackend implements SecretBackend {
    private final HttpPort http;
    private final AwsCredentials creds;
    private final Clock clock;
    private final String region, endpoint;

    public AwsSecretsManagerBackend(HttpPort http, AwsCredentials creds, Clock clock, @Value("${alphavyne.secrets.aws.region:${AWS_REGION:us-east-1}}") String region,
                                    @Value("${alphavyne.secrets.aws.endpoint:}") String endpoint) {
        this.http = http; this.creds = creds; this.clock = clock; this.region = region; this.endpoint = endpoint;
    }

    @Override public String scheme() { return "aws-sm"; }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<String> fetch(String locator) throws IOException {
        String id = locator, key = null;
        int h = locator.indexOf('#');
        if (h >= 0) { id = locator.substring(0, h); key = locator.substring(h + 1); }
        AwsCredentials.Creds c = creds.current();
        if (c == null) return Optional.empty();
        String base = endpoint == null || endpoint.isBlank() ? "https://secretsmanager." + region + ".amazonaws.com" : endpoint.replaceAll("/+$", "");
        String host = java.net.URI.create(base).getAuthority();
        byte[] body = Json.write(Map.of("SecretId", id)).getBytes(StandardCharsets.UTF_8);
        Map<String, String> extra = Map.of("x-amz-target", "secretsmanager.GetSecretValue", "content-type", "application/x-amz-json-1.1");
        Map<String, String> h2 = new java.util.LinkedHashMap<>(AwsSigner.sign("POST", host, "/", null, body, region, "secretsmanager", c.accessKey(), c.secretKey(), c.sessionToken(), clock.instant(), extra, false));
        h2.putAll(extra);
        HttpPort.Response r = http.send("POST", base + "/", h2, body);
        if (!r.ok()) return Optional.empty();
        Object s = ((Map<String, Object>) Json.parse(r.text())).get("SecretString");
        if (!(s instanceof String str) || str.isEmpty()) return Optional.empty();
        if (key == null) return Optional.of(str);
        Object v = ((Map<String, Object>) Json.parse(str)).get(key);
        return v == null ? Optional.empty() : Optional.of(String.valueOf(v));
    }
}
