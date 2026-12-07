package com.alphaxine.alphavyne.fi.internal.domain;

/** @param reconType null, "AR" or "AP". */
public record NewAccount(String code, String name, String indAsLine, String gaapLine, String reconType) {
    public NewAccount(String code, String name, String indAsLine, String gaapLine) { this(code, name, indAsLine, gaapLine, null); }
}
