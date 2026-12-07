package com.alphaxine.alphavyne.fi.internal.domain;

/**
 * Chart-of-accounts node. Group accounts are headers; only non-group accounts are postable.
 * {@code reconType} is "AR" or "AP" for sub-ledger reconciliation accounts (postings need a business partner and create open items).
 */
public record Account(
        String code,
        String name,
        AccountType type,
        boolean group,
        String parent,
        boolean active,
        String indAsLine,
        String gaapLine,
        String reconType) {

    public Account(String code, String name, AccountType type, boolean group, String parent, boolean active,
                   String indAsLine, String gaapLine) {
        this(code, name, type, group, parent, active, indAsLine, gaapLine, null);
    }

    public String lineFor(Ledger ledger) {
        return ledger == Ledger.IND_AS ? indAsLine : gaapLine;
    }
}
