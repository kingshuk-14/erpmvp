package com.alphaxine.alphavyne.fi.internal.domain;

public enum AccountType {
    ASSET, LIABILITY, EQUITY, INCOME, EXPENSE;

    /** Assets and expenses increase with debits; the rest with credits. */
    public boolean debitNormal() {
        return this == ASSET || this == EXPENSE;
    }

    /** Type is derived from the first digit of the 6-digit account code. */
    public static AccountType ofCode(String code) {
        return switch (code.charAt(0)) {
            case '1' -> ASSET;
            case '2' -> LIABILITY;
            case '3' -> EQUITY;
            case '4' -> INCOME;
            case '5' -> EXPENSE;
            default -> throw new IllegalArgumentException("Unsupported account code " + code);
        };
    }
}
