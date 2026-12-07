package com.alphaxine.alphavyne.fi.internal.domain;

public enum EntryScope {
    ALL, IND_AS, US_GAAP;

    public boolean includes(Ledger ledger) {
        return this == ALL || name().equals(ledger.name());
    }
}
