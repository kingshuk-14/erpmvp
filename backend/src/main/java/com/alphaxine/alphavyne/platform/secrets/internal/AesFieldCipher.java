package com.alphaxine.alphavyne.platform.secrets.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.secrets.api.FieldCipher;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** AES-256-GCM field cipher. Switch {@code secrets.field.enabled}; keys {@code secrets.field.keys} as "id=SECRET_REF" lines; active id {@code secrets.field.active_key}. See {@link FieldCipher}. */
@Component
public class AesFieldCipher implements FieldCipher {
    public static final String ENABLED = "secrets.field.enabled", KEYS = "secrets.field.keys", ACTIVE = "secrets.field.active_key";
    private static final String PREFIX = "enc:v1:";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,20}");
    private static final SecureRandom RANDOM = new SecureRandom();
    private final ConfigApi config;
    private final SecretRefs secrets;

    public AesFieldCipher(ConfigApi config, SecretRefs secrets) { this.config = config; this.secrets = secrets; }

    @Override public boolean enabled() { return config.bool(ENABLED, "*"); }

    @Override public boolean isEncrypted(String s) { return s != null && s.startsWith(PREFIX); }

    @Override public String keyOf(String s) {
        if (!isEncrypted(s)) return null;
        int a = PREFIX.length(), b = s.indexOf(':', a);
        return b < 0 ? null : s.substring(a, b);
    }

    private String refOf(String id) {
        for (String line : config.stringList(KEYS, "*")) {
            int eq = line.indexOf('=');
            if (eq > 0 && line.substring(0, eq).trim().equals(id)) return line.substring(eq + 1).trim();
        }
        return null;
    }

    private SecretKeySpec key(String id) {
        String ref = id == null ? null : refOf(id);
        if (ref == null || ref.isBlank()) throw new PlatformException.Conflict("Field encryption key '" + id + "' is not configured (" + KEYS + ").");
        String material = secrets.resolve(ref).orElseThrow(() -> new PlatformException.Conflict("Field encryption key '" + id + "' cannot be read from the secret store (reference " + ref + "). Nothing was stored or shown."));
        if (material.length() < 32) throw new PlatformException.Conflict("Field encryption key '" + id + "' is shorter than 32 characters.");
        try { return new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8)), "AES"); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    private String active() {
        String id = config.string(ACTIVE, "*");
        if (id == null || !ID.matcher(id).matches()) throw new PlatformException.Conflict("No active field encryption key is set (" + ACTIVE + ").");
        return id;
    }

    @Override public String encrypt(String context, String plain) {
        if (!enabled()) throw new PlatformException.Conflict("Field encryption is switched off (" + ENABLED + "); the value was not stored.");
        if (plain == null) return null;
        String id = active();
        try {
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key(id), new GCMParameterSpec(128, iv));
            c.updateAAD((context == null ? "" : context).getBytes(StandardCharsets.UTF_8));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return PREFIX + id + ":" + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array());
        } catch (GeneralSecurityException e) { throw new IllegalStateException("Encryption failed", e); }
    }

    @Override public String decrypt(String context, String stored) {
        if (!isEncrypted(stored)) return stored;
        String id = keyOf(stored);
        try {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length() + id.length() + 1));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(id), new GCMParameterSpec(128, all, 0, 12));
            c.updateAAD((context == null ? "" : context).getBytes(StandardCharsets.UTF_8));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException | NullPointerException | IndexOutOfBoundsException e) {
            throw new PlatformException.Conflict("The encrypted value cannot be read (wrong key, wrong field or altered data).");
        }
    }

    @Override public String rotate(String context, String stored) {
        if (stored == null) return null;
        if (isEncrypted(stored) && active().equals(keyOf(stored))) return stored;
        return encrypt(context, decrypt(context, stored));
    }

    @Component
    public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(
                    new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Encrypt selected fields in the database (PLATFORM-125). Off = fields that ask for encryption refuse to be saved; nothing is encrypted by this switch alone", false),
                    new ConfigKeySpec(KEYS, ValueType.STRING_LIST, "Encryption keys as id=SECRET_REFERENCE, one per line. The key itself lives in the secret store, never here", List.of()),
                    new ConfigKeySpec(ACTIVE, ValueType.STRING, "Id of the key used for new values. Change it to rotate; old values stay readable while their key stays listed", ""));
        }
    }
}
