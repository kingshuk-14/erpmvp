package com.alphaxine.alphavyne.platform.iam.internal;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** TOTP per RFC 6238 (HMAC-SHA1, 30 s step, 6 digits, the profile every authenticator app supports) over HOTP RFC 4226. */
public final class Totp {
    public static final int STEP_SECONDS = 30;
    public static final int DIGITS = 6;
    private static final String B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom RANDOM = new SecureRandom();

    private Totp() {}

    public static byte[] newSecret() {
        byte[] s = new byte[20];                 // 160 bits, the RFC 4226 recommendation
        RANDOM.nextBytes(s);
        return s;
    }

    public static String code(byte[] secret, long step) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret, "HmacSHA1"));
            byte[] msg = new byte[8];
            for (int i = 7, v = 0; i >= 0; i--) msg[i] = (byte) (step >>> (8 * (7 - i)));
            byte[] h = mac.doFinal(msg);
            int o = h[h.length - 1] & 0x0f;
            int bin = ((h[o] & 0x7f) << 24) | ((h[o + 1] & 0xff) << 16) | ((h[o + 2] & 0xff) << 8) | (h[o + 3] & 0xff);
            return String.format("%0" + DIGITS + "d", bin % 1_000_000);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static long stepAt(long epochSeconds) { return Math.floorDiv(epochSeconds, STEP_SECONDS); }

    /**
     * Returns the matching time step (within +-{@code window} steps of now) that is strictly greater than {@code lastUsedStep}, else -1.
     * The "greater than" rule is the replay protection: a code that was accepted once can never be accepted again.
     */
    public static long verify(byte[] secret, String submitted, long nowEpochSeconds, int window, long lastUsedStep) {
        if (submitted == null) return -1;
        String s = submitted.replace(" ", "").trim();
        if (s.length() != DIGITS || !s.chars().allMatch(Character::isDigit)) return -1;
        long now = stepAt(nowEpochSeconds);
        long found = -1;
        for (long st = now - window; st <= now + window; st++) {       // no early exit: constant work per attempt
            boolean eq = java.security.MessageDigest.isEqual(code(secret, st).getBytes(StandardCharsets.UTF_8), s.getBytes(StandardCharsets.UTF_8));
            if (eq && st > lastUsedStep) found = Math.max(found, st);
        }
        return found;
    }

    public static String base32(byte[] b) {
        StringBuilder sb = new StringBuilder();
        int buf = 0, bits = 0;
        for (byte x : b) {
            buf = (buf << 8) | (x & 0xff);
            bits += 8;
            while (bits >= 5) { sb.append(B32.charAt((buf >> (bits - 5)) & 31)); bits -= 5; }
        }
        if (bits > 0) sb.append(B32.charAt((buf << (5 - bits)) & 31));
        return sb.toString();
    }

    public static byte[] fromBase32(String s) {
        String t = s.replace("=", "").replace(" ", "").toUpperCase();
        byte[] out = new byte[t.length() * 5 / 8];
        int buf = 0, bits = 0, n = 0;
        for (char c : t.toCharArray()) {
            int v = B32.indexOf(c);
            if (v < 0) throw new IllegalArgumentException("not base32");
            buf = (buf << 5) | v;
            bits += 5;
            if (bits >= 8) { out[n++] = (byte) ((buf >> (bits - 8)) & 0xff); bits -= 8; }
        }
        return out;
    }

    /** The otpauth:// URI authenticator apps import (Google Key URI format). */
    public static String uri(String issuer, String account, byte[] secret) {
        String i = URLEncoder.encode(issuer, StandardCharsets.UTF_8).replace("+", "%20");
        String a = URLEncoder.encode(account, StandardCharsets.UTF_8).replace("+", "%20");
        return "otpauth://totp/" + i + ":" + a + "?secret=" + base32(secret) + "&issuer=" + i + "&algorithm=SHA1&digits=" + DIGITS + "&period=" + STEP_SECONDS;
    }
}
