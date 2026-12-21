package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.Map;

/** Read-only: the net debit movement of the expense accounts of a company in a date range (book IND_AS, local currency, minor units), for the reconciliation of Controlling with the ledger (CO-003). */
public interface ExpenseMovementQueries {
    /** @return account code to net debit (debit minus credit) of the accounts of type expense; accounts without movement are absent. */
    Map<String, Long> expenseMovement(String companyCode, LocalDate from, LocalDate to);

    /** @return account code to net credit (credit minus debit) of the accounts of type income (wave B2, CO-052); accounts without movement are absent. Default: none. */
    default Map<String, Long> incomeMovement(String companyCode, LocalDate from, LocalDate to) { return Map.of(); }

    /** Account code to name, for the accounts of the result. */
    Map<String, String> accountNames();
}
