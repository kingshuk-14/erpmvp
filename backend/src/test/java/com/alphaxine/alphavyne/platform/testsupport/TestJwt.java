package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.common.Json;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Builds JWTs for tests: arbitrary header/claims, RS256 or HS256 signing, and JWKS documents. */
public final class TestJwt {
    private TestJwt() {}

    public static KeyPair rsa() {
        try { KeyPairGenerator g = KeyPairGenerator.getInstance("RSA"); g.initialize(2048); return g.generateKeyPair(); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    public static String rs256(PrivateKey key, String kid, Map<String, Object> claims) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("alg", "RS256"); h.put("typ", "JWT"); if (kid != null) h.put("kid", kid);
        String input = b64(Json.write(h).getBytes(StandardCharsets.UTF_8)) + "." + b64(Json.write(claims).getBytes(StandardCharsets.UTF_8));
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initSign(key);
            s.update(input.getBytes(StandardCharsets.UTF_8));
            return input + "." + b64(s.sign());
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static String hs256(byte[] secret, String kid, Map<String, Object> claims) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("alg", "HS256"); h.put("typ", "JWT"); if (kid != null) h.put("kid", kid);
        String input = b64(Json.write(h).getBytes(StandardCharsets.UTF_8)) + "." + b64(Json.write(claims).getBytes(StandardCharsets.UTF_8));
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(secret, "HmacSHA256"));
            return input + "." + b64(m.doFinal(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static String unsigned(Map<String, Object> claims) {
        return b64("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8)) + "." + b64(Json.write(claims).getBytes(StandardCharsets.UTF_8)) + ".x";
    }

    public static String jwks(String kid, RSAPublicKey pub) {
        Map<String, Object> k = new LinkedHashMap<>();
        k.put("kty", "RSA"); k.put("kid", kid); k.put("use", "sig"); k.put("alg", "RS256");
        k.put("n", b64(unsigned(pub.getModulus().toByteArray())));
        k.put("e", b64(unsigned(pub.getPublicExponent().toByteArray())));
        return Json.write(Map.of("keys", java.util.List.of(k)));
    }

    private static byte[] unsigned(byte[] b) {
        if (b.length > 1 && b[0] == 0) { byte[] c = new byte[b.length - 1]; System.arraycopy(b, 1, c, 0, c.length); return c; }
        return b;
    }

    public static Map<String, Object> claims(String iss, String sub, String user, long iat, long exp) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("iss", iss); c.put("sub", sub); c.put("preferred_username", user); c.put("iat", iat); c.put("exp", exp);
        return c;
    }
}
