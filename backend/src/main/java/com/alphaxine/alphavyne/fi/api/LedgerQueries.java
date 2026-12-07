package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.List;

/** Read-only Finance facade for other modules and the AI copilot. Amounts are integer minor units of the company's local currency. */
public interface LedgerQueries {
    record AccountBalance(String code, String name, long debit, long credit) {}

    record TrialBalanceSummary(String companyCode, String framework, LocalDate asOf, String currency, int accountCount, long totalDebit,
                               long totalCredit, boolean balanced, List<AccountBalance> largest) {}

    /** @param framework IND_AS or US_GAAP; @param asOf null = all postings. */
    TrialBalanceSummary trialBalance(String companyCode, String framework, LocalDate asOf);
}
