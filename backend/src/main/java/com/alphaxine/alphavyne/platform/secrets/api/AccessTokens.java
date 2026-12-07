package com.alphaxine.alphavyne.platform.secrets.api;

/** Bearer tokens for cloud APIs, from the environment or the workload-identity/metadata endpoint. Null when none can be obtained. */
public interface AccessTokens {
    String googleToken();
}
