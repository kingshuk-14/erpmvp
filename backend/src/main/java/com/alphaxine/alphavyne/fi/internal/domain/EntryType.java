package com.alphaxine.alphavyne.fi.internal.domain;

public enum EntryType {
    STANDARD("JV"), ADJUSTING("AJ"), OPENING("OB"), REVERSAL("RV"),
    /** Year-end P&L close to retained earnings; created only by the year-end routine. */
    CLOSING("YE");

    private final String prefix;

    EntryType(String prefix) { this.prefix = prefix; }

    public String prefix() { return prefix; }
}
