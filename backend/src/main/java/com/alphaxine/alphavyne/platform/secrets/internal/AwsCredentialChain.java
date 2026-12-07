package com.alphaxine.alphavyne.platform.secrets.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.http.AwsSigner;
import com.alphaxine.alphavyne.platform.common.http.HttpPort;
import com.alphaxine.alphavyne.platform.secrets.api.AwsCredentials;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Environment keys first, then IRSA web identity via STS AssumeRoleWithWebIdentity (unsigned call; the token file is re-read at each refresh). Tested only against a local fake STS. */
@Component
public class AwsCredentialChain implements AwsCredentials {
    private static final Logger log = LoggerFactory.getLogger(AwsCredentialChain.class);
    private final HttpPort http;
    private final EnvSource env;
    private final Clock clock;
    private final String stsEndpoint;
    private Creds cached;
    private Instant expires = Instant.EPOCH;

    public AwsCredentialChain(HttpPort http, EnvSource env, Clock clock, @Value("${alphavyne.secrets.aws.sts-endpoint:}") String stsEndpoint) {
        this.http = http; this.env = env; this.clock = clock; this.stsEndpoint = stsEndpoint;
    }

    @Override
    public synchronized Creds current() {
        String ak = env.get("AWS_ACCESS_KEY_ID"), sk = env.get("AWS_SECRET_ACCESS_KEY");
        if (ak != null && !ak.isBlank() && sk != null && !sk.isBlank()) return new Creds(ak, sk, blankToNull(env.get("AWS_SESSION_TOKEN")));
        String role = env.get("AWS_ROLE_ARN"), file = env.get("AWS_WEB_IDENTITY_TOKEN_FILE");
        if (role == null || role.isBlank() || file == null || file.isBlank()) return null;
        if (cached != null && expires.isAfter(clock.instant().plusSeconds(120))) return cached;
        try {
            String token = Files.readString(Path.of(file)).trim();
            String region = env.get("AWS_REGION") == null ? "us-east-1" : env.get("AWS_REGION");
            String base = stsEndpoint == null || stsEndpoint.isBlank() ? "https://sts." + region + ".amazonaws.com" : stsEndpoint.replaceAll("/+$", "");
            String url = base + "/?Action=AssumeRoleWithWebIdentity&Version=2011-06-15&RoleSessionName=alphavyne&DurationSeconds=3600&RoleArn=" + AwsSigner.encode(role, false)
                    + "&WebIdentityToken=" + AwsSigner.encode(token, false);
            HttpPort.Response r = http.send("POST", url, Map.of("Accept", "application/json"), null);
            if (!r.ok()) { log.warn("STS web-identity exchange failed: HTTP {}", r.status()); return null; }
            @SuppressWarnings("unchecked")
            Map<String, Object> c = (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>) Json.parseObject(r.text()).get("AssumeRoleWithWebIdentityResponse")).get("AssumeRoleWithWebIdentityResult")).get("Credentials");
            cached = new Creds((String) c.get("AccessKeyId"), (String) c.get("SecretAccessKey"), (String) c.get("SessionToken"));
            expires = Instant.ofEpochSecond(((Number) c.get("Expiration")).longValue());
            return cached;
        } catch (IOException | RuntimeException e) { log.warn("STS web-identity exchange failed: {}", e.getClass().getSimpleName()); return null; }
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }
}
