package com.alphaxine.alphavyne.platform.secrets.api;

import java.util.Optional;

/**
 * Resolves secret REFERENCES to values at call time. Configuration holds only references, never values:
 * <pre>
 *   env:NAME                      process environment
 *   file:NAME  | file:/abs/path   a mounted file (Kubernetes/Docker secret); NAME is relative to alphavyne.secrets.file-dir (/run/secrets)
 *   aws-sm:SECRET_ID[#jsonKey]    AWS Secrets Manager
 *   gcp-sm:PROJECT/SECRET[/VERSION]   Google Cloud Secret Manager (default version "latest")
 *   azure-kv:VAULT/SECRET[/VERSION]   Azure Key Vault
 *   vault:PATH#FIELD              HashiCorp Vault KV v2 (mount "secret" unless alphavyne.secrets.vault.mount says otherwise)
 * </pre>
 * Values are never logged, stored or returned by any API.
 */
public interface SecretRefs {
    /** @return the value, or empty if the reference is blank, unknown, unreachable or the secret is not set (callers then fail closed). */
    Optional<String> resolve(String ref);

    /** @return the value or throw {@link IllegalStateException} naming the reference (never the value). */
    default String require(String ref) {
        return resolve(ref).orElseThrow(() -> new IllegalStateException("Secret reference '" + ref + "' cannot be resolved"));
    }

    /** True when the string looks like one of the supported references (used to refuse literal secrets in configuration). */
    static boolean isReference(String s) {
        if (s == null) return false;
        int c = s.indexOf(':');
        return c > 0 && switch (s.substring(0, c)) { case "env", "file", "aws-sm", "gcp-sm", "azure-kv", "vault" -> c < s.length() - 1; default -> false; };
    }

    /**
     * A configured secret is either a literal injected through the environment (the usual case) or a reference from the list above.
     * References are resolved here and an unresolvable one fails closed (the value is never part of the message). Blank stays blank.
     */
    static String resolveConfigured(SecretRefs refs, String name, String raw) {
        if (raw == null || raw.isBlank()) return "";
        if (!isReference(raw)) return raw;
        return refs.resolve(raw).orElseThrow(() -> new IllegalStateException(name + " is configured as the secret reference '" + raw.substring(0, raw.indexOf(':') + 1)
                + "...' which cannot be resolved; refusing to start rather than fall back to another key"));
    }
}
