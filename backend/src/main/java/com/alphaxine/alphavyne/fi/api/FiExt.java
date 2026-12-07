package com.alphaxine.alphavyne.fi.api;

/** Names of the later finance documents: intercompany elimination (FI-010), treasury (FI-011). */
public final class FiExt {
    private FiExt() {}

    public static final String ICELIM = "ICELIM", IC_PARTNER = "IC_PARTNER", TREASURY_ACCOUNT = "TREASURY_ACCOUNT";
    public static final String TREASURY_READ = "fi.treasury.read";
    public static final String P_ICELIM_RUN = "fi.icelim.run", P_ICELIM_RELEASE = "fi.icelim.release", P_ICELIM_CANCEL = "fi.icelim.cancel";
}
