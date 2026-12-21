package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.ExpenseMovementQueries;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ExpenseMovementService implements ExpenseMovementQueries {
    private final ReportService reports;
    private final LedgerStore store;

    public ExpenseMovementService(ReportService reports, LedgerStore store) { this.reports = reports; this.store = store; }

    @Override
    public Map<String, Long> expenseMovement(String companyCode, LocalDate from, LocalDate to) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (ReportService.TrialBalanceRow r : reports.trialBalance(companyCode, Ledger.IND_AS, from, to, false).rows())
            if (r.type() == AccountType.EXPENSE && r.debit() - r.credit() != 0) out.put(r.code(), r.debit() - r.credit());
        return out;
    }

    @Override
    public Map<String, Long> incomeMovement(String companyCode, LocalDate from, LocalDate to) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (ReportService.TrialBalanceRow r : reports.trialBalance(companyCode, Ledger.IND_AS, from, to, false).rows())
            if (r.type() == AccountType.INCOME && r.credit() - r.debit() != 0) out.put(r.code(), r.credit() - r.debit());
        return out;
    }

    @Override
    public Map<String, String> accountNames() {
        Map<String, String> m = new LinkedHashMap<>();
        store.accounts().forEach(a -> m.put(a.code(), a.name()));
        return m;
    }
}
