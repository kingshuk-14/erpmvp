package com.alphaxine.alphavyne.fi.internal.domain;

public enum EntryType {
    STANDARD("JV"), ADJUSTING("AJ"), OPENING("OB"), REVERSAL("RV"),
    /** Data-migration document (WP-15): opening balances and open items loaded through PostingApi.postOpening; filterable and reversible, never created by a person. */
    MIGRATION("MG"),
    /** Year-end P&L close to retained earnings; created only by the year-end routine. */
    CLOSING("YE");

    private final String prefix;

    EntryType(String prefix) { this.prefix = prefix; }

    public String prefix() { return prefix; }
}
