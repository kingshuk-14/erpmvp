package com.alphaxine.alphavyne.platform.numbering.internal;

public record NumberRange(long id, String objectKey, String scope, int fiscalYear, String prefix, int padLength,
                          long nextValue, long maxValue, boolean active, String description, int version) {

    public String format(long n) { return prefix + String.format("%0" + padLength + "d", n); }

    public String example() { return format(nextValue); }
}
