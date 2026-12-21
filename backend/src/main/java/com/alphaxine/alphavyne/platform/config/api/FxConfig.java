package com.alphaxine.alphavyne.platform.config.api;

/**
 * Key of the foreign-currency switch (WP-06). It is declared by Sales (SdConfigKeys) and read by Sales and Finance (foreign-currency receipts and realised exchange
 * differences per invoice), so the name lives here, in the shared platform API, and neither module imports the other.
 */
public final class FxConfig {
    private FxConfig() {}

    /** Per company code, default off. Off: a sales document or receipt in a foreign currency is refused and the ledger is exactly what it was before WP-06. */
    public static final String SD_FX_ENABLED = "sd.fx.enabled";
}
