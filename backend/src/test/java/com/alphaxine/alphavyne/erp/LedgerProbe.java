package com.alphaxine.alphavyne.erp;

/** Account balance (debit minus credit, company 1000) read from whatever ledger the environment runs on. */
public final class LedgerProbe {
    private LedgerProbe() {}

    public static long balance(ErpEnv e, String account) { return e.ledgerBalance.applyAsLong(account); }
}
