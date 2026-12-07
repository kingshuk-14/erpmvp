package com.alphaxine.alphavyne.wm.internal.service;

import java.math.BigInteger;
import java.util.Optional;

/**
 * EPC SGTIN-96 decoding (GS1 EPC Tag Data Standard): header 0x30, 3-bit filter, 3-bit partition, company prefix, item reference and a 38-bit serial; also the pure-identity URN
 * {@code urn:epc:id:sgtin:company.itemref.serial}. Yields the GTIN-14 and the serial. Only SGTIN-96 is decoded; any other tag type is reported as unsupported.
 */
public final class Sgtin96 {
    private Sgtin96() {}

    public record Tag(String epc, String gtin14, String serial) {}

    private static final int[] CP_BITS = {40, 37, 34, 30, 27, 24, 20}, CP_DIGITS = {12, 11, 10, 9, 8, 7, 6}, IR_BITS = {4, 7, 10, 14, 17, 20, 24}, IR_DIGITS = {1, 2, 3, 4, 5, 6, 7};

    public static Optional<Tag> decode(String epc) {
        if (epc == null) return Optional.empty();
        String s = epc.trim();
        if (s.matches("(?i)^urn:epc:id:sgtin:\\d{6,12}\\.\\d{1,7}\\.[0-9A-Za-z]{1,20}$")) {
            String[] p = s.substring("urn:epc:id:sgtin:".length()).split("\\.");
            String body = p[1].charAt(0) + p[0] + p[1].substring(1);
            if (body.length() != 13) return Optional.empty();
            return Optional.of(new Tag(s, body + Gs1.checkDigit(body), p[2]));
        }
        if (!s.matches("(?i)^[0-9a-f]{24}$")) return Optional.empty();
        BigInteger v = new BigInteger(s, 16);
        if (v.shiftRight(88).intValue() != 0x30) return Optional.empty();
        int partition = v.shiftRight(82).intValue() & 7;
        if (partition > 6) return Optional.empty();
        int cpBits = CP_BITS[partition], irBits = IR_BITS[partition];
        BigInteger cp = v.shiftRight(82 - cpBits).and(BigInteger.ONE.shiftLeft(cpBits).subtract(BigInteger.ONE));
        BigInteger ir = v.shiftRight(38).and(BigInteger.ONE.shiftLeft(irBits).subtract(BigInteger.ONE));
        BigInteger serial = v.and(BigInteger.ONE.shiftLeft(38).subtract(BigInteger.ONE));
        String cps = pad(cp.toString(), CP_DIGITS[partition]), irs = pad(ir.toString(), IR_DIGITS[partition]);
        if (cps.length() != CP_DIGITS[partition] || irs.length() != IR_DIGITS[partition]) return Optional.empty();
        String body = irs.charAt(0) + cps + irs.substring(1);
        return Optional.of(new Tag(s.toUpperCase(java.util.Locale.ROOT), body + Gs1.checkDigit(body), serial.toString()));
    }

    /** Encodes a GTIN-14 and serial as SGTIN-96 hex for a company prefix of the given length (6 to 12 digits); used by the stub reader and tests. */
    public static String encode(String gtin14, int companyPrefixDigits, int filter, long serial) {
        int partition = -1;
        for (int i = 0; i < 7; i++) if (CP_DIGITS[i] == companyPrefixDigits) partition = i;
        if (partition < 0 || !gtin14.matches("\\d{14}") || !Gs1.checkOk(gtin14) || serial < 0 || serial >= 1L << 38) throw new IllegalArgumentException("cannot encode " + gtin14 + " with " + companyPrefixDigits + " prefix digits");
        String cps = gtin14.substring(1, 1 + companyPrefixDigits), irs = gtin14.charAt(0) + gtin14.substring(1 + companyPrefixDigits, 13);
        BigInteger v = BigInteger.valueOf(0x30).shiftLeft(88).or(BigInteger.valueOf(filter & 7).shiftLeft(85)).or(BigInteger.valueOf(partition).shiftLeft(82))
                .or(new BigInteger(cps).shiftLeft(82 - CP_BITS[partition])).or(new BigInteger(irs).shiftLeft(38)).or(BigInteger.valueOf(serial));
        return pad(v.toString(16).toUpperCase(java.util.Locale.ROOT), 24);
    }

    private static String pad(String s, int len) { return s.length() >= len ? s : "0".repeat(len - s.length()) + s; }
}
