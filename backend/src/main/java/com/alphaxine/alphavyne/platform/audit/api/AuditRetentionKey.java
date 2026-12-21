package com.alphaxine.alphavyne.platform.audit.api;

/** Configuration key of the audit retention period (PLATFORM-073). The key is declared with the other retention keys in platform.privacy (PrivacyConfigKeys); audit must not depend on config. */
public final class AuditRetentionKey {
    public static final String DAYS = "audit.retention_days";

    private AuditRetentionKey() {}
}
