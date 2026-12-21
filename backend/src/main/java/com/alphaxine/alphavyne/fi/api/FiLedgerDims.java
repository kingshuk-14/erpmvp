package com.alphaxine.alphavyne.fi.api;

/**
 * Wave A2 ledger dimensions (approval A-1300, Chairman 2026-12-09): names of the reference kinds, configuration keys and permissions. Every switch defaults to OFF and nothing statutory ships.
 * With {@link #CFG_ENABLED} off the ledger is byte-identical to the ledger without this feature: dimensions are ignored on posting, entries keep hash version 2, and nothing is validated.
 */
public final class FiLedgerDims {
    private FiLedgerDims() {}

    // reference kinds (fi.record kind = "ref." + name)
    /** Per account: which dimensions are REQUIRED, OPTIONAL or FORBIDDEN on its lines, and the defaults to fill when a line gives none. Code = the six-digit account. */
    public static final String LEDGER_DIM_RULE = "LEDGER_DIM_RULE";

    // configuration keys
    public static final String CFG_ENABLED = "fi.ledger.dimensions.enabled", CFG_DEFAULT_PC = "fi.ledger.dimensions.default_profit_centre", CFG_DEFAULT_SEGMENT = "fi.ledger.dimensions.default_segment",
            CFG_REQUIRED_EXPENSE = "fi.ledger.dimensions.required.expense", CFG_REQUIRED_INCOME = "fi.ledger.dimensions.required.income", CFG_PRACTICE = "fi.ledger.dimensions.practice_dimension",
            CFG_CHECK_PERIOD_LOCK = "fi.ledger.dimensions.check_period_lock";

    // rule values
    public static final String REQUIRED = "REQUIRED", OPTIONAL = "OPTIONAL", FORBIDDEN = "FORBIDDEN";

    // permissions
    public static final String P_REPORT_READ = "fi.ledgerdim.read";

    /** Hash version of entries that carry at least one dimension (see fi.internal.domain.Hashing). Entries without dimensions keep version 2. */
    public static final int HASH_VERSION_DIMENSIONS = 3;
}
