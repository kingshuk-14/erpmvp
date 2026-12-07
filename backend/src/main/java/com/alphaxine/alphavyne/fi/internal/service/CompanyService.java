package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Switches Finance on for a company code that exists in the org module: ledger currency (taken from the org record), group
 * currency, fiscal-year start, chart-of-accounts assignment, retained-earnings account and the first fiscal year.
 */
@Service
public class CompanyService {
    static final Pattern CCY = Pattern.compile("[A-Z]{3}");

    public record EnableRequest(String companyCode, String groupCurrency, Integer fyStartMonth, Integer firstFiscalYear,
                                String copyChartFrom, String retainedEarningsAccount) {}

    private final LedgerStore store;
    private final LedgerService ledger;
    private final OrgDirectory org;
    private final MasterDataDirectory masterData;

    public CompanyService(LedgerStore store, LedgerService ledger, OrgDirectory org, MasterDataDirectory masterData) {
        this.store = store;
        this.ledger = ledger;
        this.org = org;
        this.masterData = masterData;
    }

    public List<Company> companies() { return store.companies(); }

    public Optional<Company> company(String code) { return store.company(code); }

    /** Every check of {@link #enable} without writing (the data-migration dry run uses it). */
    public List<String> validate(EnableRequest q) {
        try { plan(q); return List.of(); } catch (LedgerException e) { return e.errors(); }
    }

    private record Plan(String code, String local, String group, int start, Integer firstFy, String re, Account reAcc, Set<String> template) {}

    @Transactional
    public Company enable(EnableRequest q, String user) {
        Plan p = plan(q);
        String code = p.code(), local = p.local(), group = p.group(), re = p.re();
        int start = p.start();
        Integer firstFy = p.firstFy();
        Account reAcc = p.reAcc();
        Set<String> template = p.template();
        Company c = new Company(code, local, group, start, re);
        store.insertCompany(c);
        List<Account> all = store.accounts();
        int assigned = 0;
        for (Account a : all) {
            if (template == null || template.contains(a.code())) { store.assignAccount(code, a.code()); assigned++; }
        }
        if (reAcc != null && template != null && !template.contains(re)) { store.assignAccount(code, re); assigned++; }
        if (firstFy != null) store.insertPeriods(code, FiscalCalendar.periodsOf(firstFy, start));
        ledger.audit(user, "COMPANY_ENABLED", code + " local " + local + " group " + group + ", FY starts month " + start + ", " + assigned + " accounts assigned"
                + (firstFy == null ? "" : ", first fiscal year " + firstFy));
        return c;
    }

    private Plan plan(EnableRequest q) {
        List<String> errors = new ArrayList<>();
        String code = q.companyCode() == null ? "" : q.companyCode().trim();
        if (code.isEmpty()) errors.add("Company code is required.");
        else if (!org.companyCodeExists(code)) errors.add("Company code " + code + " does not exist (or is inactive) in the organisation structure.");
        else if (store.company(code).isPresent()) errors.add("Finance is already set up for company code " + code + ".");
        String local = code.isEmpty() ? null : org.companyCurrency(code).orElse(null);
        String group = q.groupCurrency() == null || q.groupCurrency().isBlank() ? local : q.groupCurrency().trim();
        if (group != null && (!CCY.matcher(group).matches() || !masterData.currencyExists(group))) errors.add("Group currency " + group + " is unknown or inactive.");
        if (local != null && !masterData.currencyExists(local)) errors.add("Local currency " + local + " of the company code is unknown or inactive.");
        int start = q.fyStartMonth() == null ? FiscalCalendar.DEFAULT_START_MONTH : q.fyStartMonth();
        if (start < 1 || start > 12) errors.add("Fiscal year start month must be 1-12.");
        Integer firstFy = q.firstFiscalYear();
        if (firstFy != null && (firstFy < 1990 || firstFy > 2200)) errors.add("Invalid first fiscal year.");
        String re = q.retainedEarningsAccount() == null || q.retainedEarningsAccount().isBlank() ? "320200" : q.retainedEarningsAccount().trim();
        Account reAcc = store.accounts().stream().filter(a -> a.code().equals(re)).findFirst().orElse(null);
        if (reAcc == null) errors.add("Retained-earnings account " + re + " does not exist.");
        else if (reAcc.group() || reAcc.type() != AccountType.EQUITY) errors.add("Retained-earnings account must be a postable equity account.");
        Set<String> template = null;
        if (q.copyChartFrom() != null && !q.copyChartFrom().isBlank()) {
            if (store.company(q.copyChartFrom()).isEmpty()) errors.add("Cannot copy the chart of accounts: company code " + q.copyChartFrom() + " is not set up in Finance.");
            else template = store.assignedAccounts(q.copyChartFrom());
        }
        if (!errors.isEmpty()) throw new LedgerException(errors);
        return new Plan(code, local, group, start, firstFy, re, reAcc, template);
    }

    @Transactional
    public Company setRetainedEarnings(String code, String account, String user) {
        Company c = ledger.requireCompany(code);
        Account a = store.accounts().stream().filter(x -> x.code().equals(account)).findFirst().orElse(null);
        if (a == null || a.group() || a.type() != AccountType.EQUITY) throw new LedgerException("Retained-earnings account must be a postable equity account.");
        if (!store.assignedAccounts(code).contains(account)) throw new LedgerException("Account " + account + " is not assigned to company code " + code + ".");
        if (store.closes(code).size() > 0) throw new LedgerException("A fiscal year is already closed for " + code + "; the retained-earnings account can no longer change.");
        store.updateRetainedEarnings(code, account);
        ledger.audit(user, "RETAINED_EARNINGS_ACCOUNT", code + " → " + account);
        return new Company(c.code(), c.localCurrency(), c.groupCurrency(), c.fyStartMonth(), account);
    }
}
