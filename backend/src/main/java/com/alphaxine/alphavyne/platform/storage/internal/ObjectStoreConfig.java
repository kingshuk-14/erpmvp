package com.alphaxine.alphavyne.platform.storage.internal;

import com.alphaxine.alphavyne.platform.common.http.HttpPort;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import com.alphaxine.alphavyne.platform.secrets.api.AccessTokens;
import com.alphaxine.alphavyne.platform.secrets.api.AwsCredentials;
import com.alphaxine.alphavyne.platform.storage.api.ObjectStore;
import java.nio.file.Path;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Chooses the object-store backend from configuration (the same artifact runs everywhere):
 *   alphavyne.storage.backend = local (default) | s3 | gcs
 * Credentials are secret REFERENCES (env:, file:, aws-sm:, ...), never values.
 */
@Configuration
public class ObjectStoreConfig {
    @Bean
    public ObjectStore objectStore(HttpPort http, Clock clock, SecretRefs secrets, AccessTokens gcp, AwsCredentials awsCreds,
                                   @Value("${alphavyne.storage.backend:local}") String backend,
                                   @Value("${alphavyne.storage.local.dir:./data/objects}") String localDir,
                                   @Value("${alphavyne.storage.s3.bucket:}") String s3Bucket,
                                   @Value("${alphavyne.storage.s3.region:us-east-1}") String s3Region,
                                   @Value("${alphavyne.storage.s3.endpoint:}") String s3Endpoint,
                                   @Value("${alphavyne.storage.s3.path-style:false}") boolean pathStyle,
                                   @Value("${alphavyne.storage.s3.access-key-ref:}") String accessKeyRef,
                                   @Value("${alphavyne.storage.s3.secret-key-ref:}") String secretKeyRef,
                                   @Value("${alphavyne.storage.s3.session-token-ref:}") String sessionTokenRef,
                                   @Value("${alphavyne.storage.gcs.bucket:}") String gcsBucket,
                                   @Value("${alphavyne.storage.gcs.endpoint:}") String gcsEndpoint,
                                   @Value("${alphavyne.storage.gcs.token-ref:}") String gcsTokenRef) {
        switch (backend == null ? "local" : backend.trim().toLowerCase()) {
            case "local": return new LocalDiskObjectStore(Path.of(localDir));
            case "s3":
                if (s3Bucket.isBlank()) throw new IllegalStateException("alphavyne.storage.s3.bucket is required for backend s3");
                boolean byRef = !accessKeyRef.isBlank() || !secretKeyRef.isBlank();     // explicit references, else the AWS credential chain (env keys, IRSA)
                if (byRef) { requireRef(accessKeyRef); requireRef(secretKeyRef); }
                if (!sessionTokenRef.isBlank()) requireRef(sessionTokenRef);
                return new S3ObjectStore(http, clock, s3Bucket, s3Region, s3Endpoint, pathStyle, () -> {
                    if (!byRef) { AwsCredentials.Creds c = awsCreds.current(); return c == null ? null : new S3ObjectStore.Creds(c.accessKey(), c.secretKey(), c.sessionToken()); }
                    return new S3ObjectStore.Creds(secrets.resolve(accessKeyRef).orElse(null), secrets.resolve(secretKeyRef).orElse(null), sessionTokenRef.isBlank() ? null : secrets.resolve(sessionTokenRef).orElse(null));
                });
            case "gcs":
                if (gcsBucket.isBlank()) throw new IllegalStateException("alphavyne.storage.gcs.bucket is required for backend gcs");
                if (!gcsTokenRef.isBlank()) requireRef(gcsTokenRef);
                return new GcsObjectStore(http, gcsBucket, gcsEndpoint, () -> gcsTokenRef.isBlank() ? gcp.googleToken() : secrets.resolve(gcsTokenRef).orElse(null));
            default: throw new IllegalStateException("alphavyne.storage.backend must be local, s3 or gcs (was '" + backend + "')");
        }
    }

    private static void requireRef(String ref) {
        if (!SecretRefs.isReference(ref)) throw new IllegalStateException("Storage credentials must be secret references such as env:NAME, never literal values");
    }
}
