package com.alphaxine.alphavyne.platform.common.http;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** AWS Signature Version 4 for any method and byte body (S3, Secrets Manager). Pure JDK crypto; checked against the published AWS "get-vanilla" test vector. */
public final class AwsSigner {
    private AwsSigner() {}

    /**
     * @param path   canonical (already URI-encoded) absolute path, e.g. "/bucket/a/b"
     * @param query  canonical query string (sorted, encoded) or null
     * @param extra  extra headers to sign (lower-case names), may be null
     * @param signContentSha whether x-amz-content-sha256 is added and signed (required by S3)
     * @return headers to send (x-amz-date, x-amz-content-sha256 if asked, x-amz-security-token if any, Authorization); {@code host} is signed but not returned
     */
    public static Map<String, String> sign(String method, String host, String path, String query, byte[] body, String region, String service,
                                           String accessKey, String secretKey, String sessionToken, Instant now, Map<String, String> extra, boolean signContentSha) {
        String amzDate = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC).format(now);
        String date = amzDate.substring(0, 8);
        String payloadHash = hex(sha256(body == null ? new byte[0] : body));
        TreeMap<String, String> signed = new TreeMap<>();
        signed.put("host", host);
        signed.put("x-amz-date", amzDate);
        if (signContentSha) signed.put("x-amz-content-sha256", payloadHash);
        if (sessionToken != null) signed.put("x-amz-security-token", sessionToken);
        if (extra != null) extra.forEach((k, v) -> signed.put(k.toLowerCase(), v.trim()));
        StringBuilder ch = new StringBuilder();
        signed.forEach((k, v) -> ch.append(k).append(':').append(v.trim()).append('\n'));
        String signedHeaders = String.join(";", signed.keySet());
        String canonical = method + "\n" + path + "\n" + (query == null ? "" : query) + "\n" + ch + "\n" + signedHeaders + "\n" + payloadHash;
        String scope = date + "/" + region + "/" + service + "/aws4_request";
        String toSign = "AWS4-HMAC-SHA256\n" + amzDate + "\n" + scope + "\n" + hex(sha256(canonical.getBytes(StandardCharsets.UTF_8)));
        byte[] k = hmac(("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8), date);
        k = hmac(k, region);
        k = hmac(k, service);
        k = hmac(k, "aws4_request");
        Map<String, String> out = new LinkedHashMap<>();
        out.put("x-amz-date", amzDate);
        if (signContentSha) out.put("x-amz-content-sha256", payloadHash);
        if (sessionToken != null) out.put("x-amz-security-token", sessionToken);
        out.put("Authorization", "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + scope + ", SignedHeaders=" + signedHeaders + ", Signature=" + hex(hmac(k, toSign)));
        return out;
    }

    /** RFC 3986 percent-encoding as AWS requires (unreserved kept; '/' kept when {@code keepSlash}). */
    public static String encode(String s, boolean keepSlash) {
        StringBuilder b = new StringBuilder();
        for (byte c : s.getBytes(StandardCharsets.UTF_8)) {
            int x = c & 0xff;
            if ((x >= 'A' && x <= 'Z') || (x >= 'a' && x <= 'z') || (x >= '0' && x <= '9') || x == '-' || x == '_' || x == '.' || x == '~' || (keepSlash && x == '/')) b.append((char) x);
            else b.append('%').append(String.format("%02X", x));
        }
        return b.toString();
    }

    public static byte[] sha256(byte[] b) {
        try { return MessageDigest.getInstance("SHA-256").digest(b); } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    static byte[] hmac(byte[] key, String data) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            return m.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public static String hex(byte[] b) { return HexFormat.of().formatHex(b); }
}
