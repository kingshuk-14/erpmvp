package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.LedgerQueries;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class LedgerQueriesImpl implements LedgerQueries {
    private final ReportService reports;

    public LedgerQueriesImpl(ReportService reports) { this.reports = reports; }

    @Override
    public TrialBalanceSummary trialBalance(String companyCode, String framework, LocalDate asOf) {
        Ledger l;
        try { l = Ledger.valueOf(framework == null ? "IND_AS" : framework); }
        catch (IllegalArgumentException e) { throw new LedgerException("Unknown framework: " + framework); }
        ReportService.TrialBalance tb = reports.trialBalance(companyCode, l, null, asOf, false);
        List<AccountBalance> largest = tb.rows().stream()
                .sorted(Comparator.comparingLong((ReportService.TrialBalanceRow r) -> Math.max(r.debit(), r.credit())).reversed())
                .limit(5).map(r -> new AccountBalance(r.code(), r.name(), r.debit(), r.credit())).toList();
        return new TrialBalanceSummary(companyCode, l.name(), asOf, tb.currency(), tb.rows().size(), tb.totalDebit(), tb.totalCredit(), tb.balanced(), largest);
    }
}
