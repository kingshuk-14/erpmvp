package com.alphaxine.alphavyne.fi.internal.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * SHA-256 hash chain over a length-prefixed canonical encoding (no delimiter-injection ambiguity). One chain per company code.
 * Version 1 is the Phase-0 encoding and is kept so upgraded databases still verify; version 2 adds company, currencies,
 * transaction / group amounts, rate and partner. Every new entry is written with {@link #CURRENT}, except an entry with at least one ledger
 * dimension (A-1300), which is written with {@link #DIMENSIONS}.
 *
 * <p>Version 3 (wave A2) is version 2 with the marker "v3" and, after the partner of each line, its five dimensions in the fixed order
 * cost centre, profit centre, segment, project, WBS (an absent value is encoded as "-"). It is chosen per entry by {@link #versionFor}: an entry
 * WITHOUT any dimension keeps version 2 and therefore hashes byte-identically to the ledger before the feature existed, which is what makes
 * fi.ledger.dimensions.enabled=false an identical ledger. Verification dispatches on the version stored with the entry, so every entry written
 * before this version still verifies, and a dimension added to or removed from a version 3 line breaks its hash like any other field.
 */
public final class Hashing {
    private Hashing() {}

    public static final int CURRENT = 2;

    /** Hash version of an entry that carries ledger dimensions. */
    public static final int DIMENSIONS = 3;

    /** The version a NEW entry is written with: 3 when any line has a dimension, else {@link #CURRENT}. */
    public static int versionFor(java.util.List<JournalLine> lines) {
        for (JournalLine l : lines) if (l.dims() != null) return DIMENSIONS;
        return CURRENT;
    }

    public static String hashOf(JournalEntry e) {
        return switch (e.hashVersion()) {
            case 1 -> v1(e);
            case 2 -> v2(e);
            case 3 -> v3(e);
            default -> throw new IllegalArgumentException("Unknown hash version " + e.hashVersion());
        };
    }

    private static String v1(JournalEntry e) {
        StringBuilder sb = new StringBuilder();
        put(sb, e.prevHash());
        put(sb, e.number());
        put(sb, e.date().toString());
        put(sb, e.type().name());
        put(sb, e.scope().name());
        put(sb, e.narration());
        put(sb, e.reference());
        put(sb, e.postedBy());
        put(sb, e.postedAt().toString());
        put(sb, e.reversalOf() == null ? "-" : e.reversalOf());
        put(sb, String.valueOf(e.lines().size()));
        for (JournalLine l : e.lines()) {
            put(sb, l.account());
            put(sb, Long.toString(l.debit()));
            put(sb, Long.toString(l.credit()));
            put(sb, l.memo());
        }
        return sha256(sb.toString());
    }

    private static String v2(JournalEntry e) {
        StringBuilder sb = new StringBuilder();
        put(sb, "v2");
        put(sb, e.companyCode());
        put(sb, e.prevHash());
        put(sb, e.number());
        put(sb, e.date().toString());
        put(sb, e.type().name());
        put(sb, e.scope().name());
        put(sb, e.narration());
        put(sb, e.reference());
        put(sb, e.localCurrency());
        put(sb, e.groupCurrency());
        put(sb, e.postedBy());
        put(sb, e.postedAt().toString());
        put(sb, e.reversalOf() == null ? "-" : e.reversalOf());
        put(sb, String.valueOf(e.lines().size()));
        for (JournalLine l : e.lines()) {
            put(sb, l.account());
            put(sb, Long.toString(l.debit()));
            put(sb, Long.toString(l.credit()));
            put(sb, l.memo());
            put(sb, l.currency());
            put(sb, Long.toString(l.txnDebit()));
            put(sb, Long.toString(l.txnCredit()));
            put(sb, l.rate() == null ? "" : l.rate().stripTrailingZeros().toPlainString());
            put(sb, Long.toString(l.groupDebit()));
            put(sb, Long.toString(l.groupCredit()));
            put(sb, l.partner() == null ? "-" : l.partner());
        }
        return sha256(sb.toString());
    }

    private static String v3(JournalEntry e) {
        StringBuilder sb = new StringBuilder();
        put(sb, "v3");
        put(sb, e.companyCode());
        put(sb, e.prevHash());
        put(sb, e.number());
        put(sb, e.date().toString());
        put(sb, e.type().name());
        put(sb, e.scope().name());
        put(sb, e.narration());
        put(sb, e.reference());
        put(sb, e.localCurrency());
        put(sb, e.groupCurrency());
        put(sb, e.postedBy());
        put(sb, e.postedAt().toString());
        put(sb, e.reversalOf() == null ? "-" : e.reversalOf());
        put(sb, String.valueOf(e.lines().size()));
        for (JournalLine l : e.lines()) {
            put(sb, l.account());
            put(sb, Long.toString(l.debit()));
            put(sb, Long.toString(l.credit()));
            put(sb, l.memo());
            put(sb, l.currency());
            put(sb, Long.toString(l.txnDebit()));
            put(sb, Long.toString(l.txnCredit()));
            put(sb, l.rate() == null ? "" : l.rate().stripTrailingZeros().toPlainString());
            put(sb, Long.toString(l.groupDebit()));
            put(sb, Long.toString(l.groupCredit()));
            put(sb, l.partner() == null ? "-" : l.partner());
            var d = l.dims();
            put(sb, d == null || d.costCentre() == null ? "-" : d.costCentre());
            put(sb, d == null || d.profitCentre() == null ? "-" : d.profitCentre());
            put(sb, d == null || d.segment() == null ? "-" : d.segment());
            put(sb, d == null || d.project() == null ? "-" : d.project());
            put(sb, d == null || d.wbs() == null ? "-" : d.wbs());
        }
        return sha256(sb.toString());
    }

    private static void put(StringBuilder sb, String s) {
        String v = s == null ? "" : s;
        sb.append(v.length()).append(':').append(v).append(';');
    }

    public static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
