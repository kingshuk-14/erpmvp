package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.AuditRecord;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalPeriod;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.NewAccount;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.IntegrityResult;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.ReportService;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** General ledger API. Every company-specific call needs a company code inside the caller's COMPANY_CODE scope. */
@RestController
@RequestMapping("/api/finance")
public class FinanceController {

    // ---- request / response shapes -----------------------------------------------------------

    public record AccountView(String code, String name, AccountType type, boolean group, String parent, boolean active,
                              Map<String, String> map, String reconType, Boolean assigned, Boolean deletionFlag) {
        static AccountView of(Account a, Set<String> assigned) { return of(a, assigned, null); }

        static AccountView of(Account a, Set<String> assigned, Set<String> flagged) {
            Map<String, String> map = null;
            if (!a.group()) {
                map = new LinkedHashMap<>();
                map.put("IND_AS", a.indAsLine());
                map.put("US_GAAP", a.gaapLine());
            }
            return new AccountView(a.code(), a.name(), a.type(), a.group(), a.parent(), a.active(), map, a.reconType(),
                    assigned == null ? null : assigned.contains(a.code()), flagged == null ? null : flagged.contains(a.code()));
        }
    }

    public record EntryView(String companyCode, long seq, String number, LocalDate date, String periodId, int fy, EntryType type,
                            EntryScope scope, String narration, String reference, String localCurrency, String groupCurrency,
                            List<JournalLine> lines, String postedBy, Instant postedAt, String reversalOf, String reversedBy,
                            String prevHash, String hash, int hashVersion) {
        static EntryView of(JournalEntry e, String reversedBy) {
            return new EntryView(e.companyCode(), e.seq(), e.number(), e.date(), e.periodId(), e.fy(), e.type(), e.scope(),
                    e.narration(), e.reference(), e.localCurrency(), e.groupCurrency(), e.lines(), e.postedBy(), e.postedAt(),
                    e.reversalOf(), reversedBy, e.prevHash(), e.hash(), e.hashVersion());
        }
    }

    public record NewAccountRequest(String code, String name, Map<String, String> map, String reconType, String companyCode) {}

    public record AssignRequest(List<String> accounts) {}

    public record LineRequest(String account, Long debit, Long credit, String memo, String currency, BigDecimal rate, String partner, com.alphaxine.alphavyne.fi.api.LineDimensions dimensions) {}

    public record PostEntryRequest(String companyCode, LocalDate date, EntryType type, EntryScope scope, String narration,
                                   String reference, List<LineRequest> lines) {}

    public record ReverseRequest(String companyCode, String number, LocalDate date, String reason, String reasonCode) {
        public ReverseRequest(String companyCode, String number, LocalDate date, String reason) { this(companyCode, number, date, reason, null); }
    }

    public record StatusRequest(String companyCode, PeriodStatus status) {}

    public record FiscalYearRequest(String companyCode, Integer startYear) {}

    public record RetainedEarningsRequest(String account) {}

    // ---- wiring ----------------------------------------------------------------------------------

    private final LedgerService ledger;
    private final ReportService reports;
    private final LedgerStore store;
    private final CompanyService companies;

    private final com.alphaxine.alphavyne.fi.internal.service.JournalRequestService journals;
    private final com.alphaxine.alphavyne.fi.internal.service.ReversalService reversals;

    public FinanceController(LedgerService ledger, ReportService reports, LedgerStore store, CompanyService companies,
                             com.alphaxine.alphavyne.fi.internal.service.JournalRequestService journals, com.alphaxine.alphavyne.fi.internal.service.ReversalService reversals) {
        this.reversals = reversals;
        this.journals = journals;
        this.ledger = ledger;
        this.reports = reports;
        this.store = store;
        this.companies = companies;
    }

    // ---- companies -------------------------------------------------------------------------------------

    @GetMapping("/companies")
    @RequirePermission(FiPermissions.COMPANY_READ)
    public List<Company> companies() {
        Principal who = CurrentUser.require();
        return companies.companies().stream().filter(c -> who.canAccess(Principal.SCOPE_COMPANY_CODE, c.code())).toList();
    }

    @PostMapping("/companies")
    @RequirePermission(FiPermissions.COMPANY_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public Company enableCompany(@RequestBody CompanyService.EnableRequest req) {
        // Switching on a new company code is a global act: it needs unrestricted company-code scope (like creating one in the org module).
        Principal who = CurrentUser.require();
        if (!who.unrestricted(Principal.SCOPE_COMPANY_CODE)) {
            throw new com.alphaxine.alphavyne.platform.common.PlatformException.Forbidden("Setting up Finance for a company code needs access to all company codes.");
        }
        return companies.enable(req, CurrentUser.username());
    }

    @PutMapping("/companies/{code}/retained-earnings")
    @RequirePermission(FiPermissions.COMPANY_UPDATE)
    public Company setRetainedEarnings(@PathVariable("code") String code, @RequestBody RetainedEarningsRequest req) {
        CompanyScope.require(code);
        return companies.setRetainedEarnings(code, req.account(), CurrentUser.username());
    }

    @PostMapping("/companies/{code}/accounts")
    @RequirePermission(FiPermissions.ACCOUNT_ASSIGN)
    public Map<String, Integer> assignAccounts(@PathVariable("code") String code, @RequestBody AssignRequest req) {
        CompanyScope.require(code);
        return Map.of("assigned", ledger.assignAccounts(code, req.accounts(), CurrentUser.username()));
    }

    // ---- accounts ---------------------------------------------------------------------------------------------

    /** The shared account master; with {@code company} each row also says whether it is assigned to that company. */
    @GetMapping("/accounts")
    @RequirePermission(FiPermissions.ACCOUNT_READ)
    public List<AccountView> accounts(@RequestParam(name = "company", required = false) String company) {
        Set<String> assigned = null;
        if (company != null && !company.isBlank()) assigned = store.assignedAccounts(CompanyScope.require(company));
        Set<String> a = assigned;
        Set<String> flagged = store.deletionFlagged();
        return store.accounts().stream().map(x -> AccountView.of(x, a, flagged)).toList();
    }

    @PostMapping("/accounts")
    @RequirePermission(FiPermissions.ACCOUNT_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountView addAccount(@RequestBody NewAccountRequest req) {
        String company = req.companyCode() == null || req.companyCode().isBlank() ? null : CompanyScope.require(req.companyCode());
        Map<String, String> m = req.map() == null ? Map.of() : req.map();
        Account a = ledger.addAccount(new NewAccount(req.code(), req.name(), m.get("IND_AS"), m.get("US_GAAP"), req.reconType()), company, CurrentUser.username());
        return AccountView.of(a, null);
    }

    public record AccountUpdateRequest(String name, Map<String, String> map, Boolean active, Boolean deletionFlag) {}

    /** FI-012: rename, remap to the reporting lines, block or unblock for posting, flag for deletion. Nothing is posted and nothing is deleted. */
    @PutMapping("/accounts/{code}")
    @RequirePermission(FiA1.P_ACCOUNT_UPDATE)
    public AccountView updateAccount(@PathVariable("code") String code, @RequestBody AccountUpdateRequest req) {
        Map<String, String> m = req.map() == null ? Map.of() : req.map();
        Account a = ledger.updateAccount(code, new LedgerService.AccountChange(req.name(), m.get("IND_AS"), m.get("US_GAAP"), req.active(), req.deletionFlag()), CurrentUser.username());
        return AccountView.of(a, null, store.deletionFlagged());
    }

    // ---- periods -------------------------------------------------------------------------------------------------

    @GetMapping("/periods")
    @RequirePermission(FiPermissions.PERIOD_READ)
    public List<FiscalPeriod> periods(@RequestParam(name = "company") String company) {
        return store.periods(CompanyScope.require(company));
    }

    @PostMapping("/periods/{id}/status")
    @RequirePermission(FiPermissions.PERIOD_UPDATE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setPeriodStatus(@PathVariable("id") String id, @RequestBody StatusRequest req) {
        ledger.setPeriodStatus(CompanyScope.require(req.companyCode()), id, req.status(), CurrentUser.username());
    }

    @PostMapping("/fiscal-years")
    @RequirePermission(FiPermissions.FISCAL_YEAR_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public void addFiscalYear(@RequestBody FiscalYearRequest req) {
        if (req.startYear() == null) throw new LedgerException("Invalid fiscal year.");
        ledger.addFiscalYear(CompanyScope.require(req.companyCode()), req.startYear(), CurrentUser.username());
    }

    // ---- journal ---------------------------------------------------------------------------------------------------

    @GetMapping("/entries")
    @RequirePermission(FiPermissions.JOURNAL_READ)
    public List<EntryView> entries(@RequestParam(name = "company") String company) {
        CompanyScope.require(company);
        Map<String, String> reversals = store.reversals(company);
        return store.entries(company).stream().map(e -> EntryView.of(e, reversals.get(e.number()))).toList();
    }

    @PostMapping("/entries")
    @RequirePermission(FiPermissions.JOURNAL_POST)
    @ResponseStatus(HttpStatus.CREATED)
    public EntryView post(@RequestBody PostEntryRequest req) {
        CompanyScope.require(req.companyCode());
        journals.assertDirectPostingAllowed(req.companyCode());
        List<Draft.DraftLine> lines = req.lines() == null ? List.of() : req.lines().stream()
                .map(l -> l == null ? new Draft.DraftLine(null, null, null, null)
                        : new Draft.DraftLine(l.account(), l.debit(), l.credit(), l.memo(), l.currency(), l.rate(), l.partner(), l.dimensions()))
                .toList();
        // reversalOf is never taken from the client: reversals go through /entries/reverse only.
        Draft draft = new Draft(req.companyCode(), req.date(), req.type(), req.scope(), req.narration(), req.reference(), lines, null);
        return EntryView.of(ledger.post(draft, CurrentUser.username()), null);
    }

    @PostMapping("/entries/reverse")
    @RequirePermission(FiPermissions.JOURNAL_REVERSE)
    @ResponseStatus(HttpStatus.CREATED)
    public EntryView reverse(@RequestBody ReverseRequest req) {
        CompanyScope.require(req.companyCode());
        journals.assertDirectPostingAllowed(req.companyCode());
        return EntryView.of(reversals.reverse(req.companyCode(), req.number(), req.date(), req.reasonCode(), req.reason(), CurrentUser.username()), null);
    }

    // ---- reports ---------------------------------------------------------------------------------------------------

    @GetMapping("/trial-balance")
    @RequirePermission(FiPermissions.REPORT_READ)
    public ReportService.TrialBalance trialBalance(
            @RequestParam(name = "company") String company,
            @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam(name = "basis", defaultValue = "LOCAL") String basis,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return reports.trialBalance(CompanyScope.require(company), framework, from, asOf, "GROUP".equalsIgnoreCase(basis));
    }

    @GetMapping("/general-ledger")
    @RequirePermission(FiPermissions.REPORT_READ)
    public ReportService.GeneralLedger generalLedger(
            @RequestParam(name = "company") String company,
            @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam(name = "account") String account,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.generalLedger(CompanyScope.require(company), framework, account, from, to);
    }

    @GetMapping("/statements/balance-sheet")
    @RequirePermission(FiPermissions.REPORT_READ)
    public ReportService.BalanceSheet balanceSheet(
            @RequestParam(name = "company") String company,
            @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam(name = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return reports.balanceSheet(CompanyScope.require(company), framework, asOf);
    }

    @GetMapping("/statements/income-statement")
    @RequirePermission(FiPermissions.REPORT_READ)
    public ReportService.IncomeStatement incomeStatement(
            @RequestParam(name = "company") String company,
            @RequestParam(name = "framework", defaultValue = "IND_AS") Ledger framework,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.incomeStatement(CompanyScope.require(company), framework, from, to);
    }

    // ---- integrity and audit ---------------------------------------------------------------------------------------

    @GetMapping("/integrity")
    @RequirePermission(FiPermissions.INTEGRITY_READ)
    public IntegrityResult integrity(@RequestParam(name = "company") String company) {
        return ledger.verifyChain(CompanyScope.require(company));
    }

    @GetMapping("/audit")
    @RequirePermission(FiPermissions.AUDIT_READ)
    public List<AuditRecord> audit() {
        return store.audit();
    }
}
