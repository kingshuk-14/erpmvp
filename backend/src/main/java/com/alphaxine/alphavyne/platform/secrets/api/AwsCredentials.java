package com.alphaxine.alphavyne.platform.secrets.api;

/**
 * AWS credentials without any secret in configuration: AWS_ACCESS_KEY_ID/AWS_SECRET_ACCESS_KEY (+AWS_SESSION_TOKEN) from the environment, else
 * web-identity federation (EKS IRSA: AWS_ROLE_ARN + AWS_WEB_IDENTITY_TOKEN_FILE, exchanged at STS, cached until shortly before expiry).
 * EC2 instance profile / ECS task roles are not implemented.
 */
public interface AwsCredentials {
    record Creds(String accessKey, String secretKey, String sessionToken) {}

    /** @return credentials, or null if none can be obtained (callers then fail closed). */
    Creds current();
}
