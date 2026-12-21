package com.alphaxine.alphavyne.gapw2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.secrets.api.SecretRefs;
import com.alphaxine.alphavyne.platform.secrets.internal.AesFieldCipher;
import com.alphaxine.alphavyne.platform.testsupport.MapConfig;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** PLATFORM-125: field encryption fails closed, binds the value to its field, and rotates keys. */
class W2FieldCipherTest {
    final MapConfig cfg = new MapConfig();
    final Map<String, String> store = new HashMap<>();
    final SecretRefs secrets = ref -> Optional.ofNullable(store.get(ref));
    final AesFieldCipher cipher = new AesFieldCipher(cfg, secrets);

    void setUp() {
        store.put("K1", "k1-key-material-0123456789-0123456789-abcdef");
        store.put("K2", "k2-key-material-0123456789-0123456789-abcdef");
        cfg.put(AesFieldCipher.ENABLED, true).put(AesFieldCipher.KEYS, List.of("k1=K1", "k2=K2")).put(AesFieldCipher.ACTIVE, "k1");
    }

    @Test void offByDefaultRefusesToStoreAnything() {
        assertThrows(PlatformException.Conflict.class, () -> cipher.encrypt("a.b", "secret"));
        assertEquals("plain", cipher.decrypt("a.b", "plain"), "a plain value is returned as it is");
    }

    @Test void roundTripAndContextBinding() {
        setUp();
        String s = cipher.encrypt("hcm.EMPBANK.accountNumber", "123456789012");
        assertTrue(cipher.isEncrypted(s) && s.startsWith("enc:v1:k1:") && !s.contains("1234"));
        assertNotEquals(s, cipher.encrypt("hcm.EMPBANK.accountNumber", "123456789012"), "a new random nonce every time");
        assertEquals("123456789012", cipher.decrypt("hcm.EMPBANK.accountNumber", s));
        assertThrows(PlatformException.Conflict.class, () -> cipher.decrypt("hcm.EMPBANK.other", s), "moved to another field");
        assertThrows(PlatformException.Conflict.class, () -> cipher.decrypt("hcm.EMPBANK.accountNumber", s.substring(0, s.length() - 4) + "AAAA"), "altered");
    }

    @Test void failsClosedWhenTheKeyCannotBeResolved() {
        setUp();
        String s = cipher.encrypt("x", "v");
        store.remove("K1");
        assertThrows(PlatformException.Conflict.class, () -> cipher.decrypt("x", s));
        assertThrows(PlatformException.Conflict.class, () -> cipher.encrypt("x", "v"));
        store.put("K1", "short");
        assertThrows(PlatformException.Conflict.class, () -> cipher.encrypt("x", "v"), "too short a key");
        cfg.put(AesFieldCipher.ACTIVE, "");
        assertThrows(PlatformException.Conflict.class, () -> cipher.encrypt("x", "v"), "no active key");
    }

    @Test void rotationMovesValuesToTheActiveKeyAndOldOnesStayReadable() {
        setUp();
        String old = cipher.encrypt("x", "v");
        assertEquals("k1", cipher.keyOf(old));
        cfg.put(AesFieldCipher.ACTIVE, "k2");
        assertEquals("v", cipher.decrypt("x", old), "k1 stays listed");
        String moved = cipher.rotate("x", old);
        assertEquals("k2", cipher.keyOf(moved));
        assertEquals(moved, cipher.rotate("x", moved), "already on the active key");
        assertEquals("k2", cipher.keyOf(cipher.rotate("x", "plain value")), "a plain value is encrypted");
        assertFalse(cipher.keyOf("plain") != null);
    }
}
