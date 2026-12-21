package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.Map;

/** Read-only, for Controlling (FI-CO reconciliation by ledger dimension, A-1300). Local currency, minor units, book IND_AS, closing entries left out. */
public interface LedgerDimensionQueries {
    /** True when ledger dimensions are switched on for the company (fi.ledger.dimensions.enabled). */
    boolean enabled(String companyCode);

    /**
     * Net debit (debit minus credit) of the expense accounts by cost centre and account.
     * @return cost centre ("" = lines that carry no cost centre) to account code to net debit; entries without movement are absent.
     */
    Map<String, Map<String, Long>> expenseMovementByCostCentre(String companyCode, LocalDate from, LocalDate to);
}
