package com.alphaxine.alphavyne.platform.secrets.api;

/**
 * Field-level encryption for values that must not be readable in the database (PLATFORM-125): AES-256-GCM, keys named in configuration and resolved from the secret store at the moment of use, never stored
 * with the data. A stored value says which key made it ("enc:v1:KEYID:..."), so keys can be rotated: new values use the active key, old ones stay readable until re-encrypted. Fail closed: with the feature off,
 * no active key or a key that cannot be resolved, {@link #encrypt} refuses (the caller must not store the plain value) and {@link #decrypt} of an encrypted value refuses.
 */
public interface FieldCipher {
    boolean enabled();

    /** Encrypts with the active key. {@code context} (for example "hcm.EMPBANK.accountNumber") is authenticated: the value cannot be moved to another field. */
    String encrypt(String context, String plain);

    /** Plain text of a value made by {@link #encrypt}; a value that is not encrypted is returned unchanged. */
    String decrypt(String context, String stored);

    boolean isEncrypted(String stored);

    /** Re-encrypts with the active key (key rotation); a plain value is encrypted. Returns the input when it already uses the active key. */
    String rotate(String context, String stored);

    /** The key id that made this value, or null for a plain value. */
    String keyOf(String stored);
}
