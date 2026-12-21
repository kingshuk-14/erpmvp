package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.api.OpeningBalanceRequest;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * General-ledger opening balances from the legacy trial balance: one balanced document per company code and date, entry type MIGRATION (number prefix MG), posted
 * through {@code PostingApi.postOpening}. Accounts that are AR / AP control accounts are refused here: their balances arrive as open items (OPEN_ITEM) so the
 * sub-ledger and the ledger agree. Amounts are major units (1234.56) in the company's local currency.
 */
@Component
public class OpeningBalanceImporter implements ImportHandler {
    private final LedgerService ledger;
    private final LedgerStore store;
    private final PostingApi posting;
    private final OrgDirectory org;
    private final MasterDataDirectory md;

    public OpeningBalanceImporter(LedgerService ledger, LedgerStore store, PostingApi posting, OrgDirectory org, MasterDataDirectory md) {
        this.ledger = ledger;
        this.store = store;
        this.posting = posting;
        this.org = org;
        this.md = md;
    }

    @Override public String code() { return "OPENING_BALANCE"; }

    @Override public String module() { return "fi"; }

    @Override public String title() { return "Opening balances (general ledger)"; }

    @Override public String description() {
        return "The legacy trial balance as one balanced MIGRATION document (prefix MG) per company code and date. Debits must equal credits per company code and date. AR / AP control accounts are not accepted: load them with the open-item importers. "
                + "Include the migration clearing account line that balances the sub-ledger and stock loads you do separately. Rolling a batch back reverses the documents (the originals stay in the ledger).";
    }

    @Override public int order() { return 70; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("companyCode", "Company code", "A company code set up in Finance", "C100"),
                ImportColumn.req("postingDate", "Posting date", "The cut-over date, YYYY-MM-DD; its fiscal period must exist and be open", "2026-04-01"),
                ImportColumn.req("account", "Account", "A postable account assigned to the company code", "160200"),
                ImportColumn.opt("debit", "Debit", "Major units, e.g. 1500000.00; leave empty on a credit line", "1500000.00"),
                ImportColumn.opt("credit", "Credit", "Major units; leave empty on a debit line", ""),
                ImportColumn.opt("memo", "Memo", "Line text", "Opening balance"));
    }

    @Override public List<String> keyColumns() { return List.of("companyCode", "postingDate", "account"); }

    @Override public String permission() { return FiPermissions.OPENING_BALANCE_IMPORT; }

    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.REVERSE; }

    @Override public boolean atomicBatch() { return true; }

    private record Parsed(ImportRow row, String company, LocalDate date, String account, long debit, long credit, String memo) {}

    /** Parses one row; adds the problems to the row and returns null if there were any. */
    private Parsed parse(ImportRow r, Map<String, Account> accounts) {
        int before = r.errors().size();
        String company = r.get("companyCode");
        String ccy = org.companyCurrency(company).orElse(null);
        if (ccy == null) r.error("Company code " + company + " does not exist or is inactive in the organisation structure.");
        LocalDate date = null;
        try { date = ImportParse.dateBetween(r.get("postingDate"), LocalDate.of(1990, 1, 1), LocalDate.of(2100, 12, 31)); } catch (IllegalArgumentException e) { r.error("Posting date: " + e.getMessage()); }
        Account acc = accounts.get(r.get("account"));
        if (acc == null) r.error("Account " + r.get("account") + " does not exist.");
        else if (acc.reconType() != null) r.error("Account " + acc.code() + " is the " + acc.reconType() + " control account: import its balance as open items (importer OPEN_ITEM) so the sub-ledger agrees with the ledger.");
        int mu = ccy == null ? -1 : md.currencyMinorUnits(ccy).orElse(-1);
        long dr = 0, cr = 0;
        if (mu >= 0) {
            try { if (r.opt("debit") != null) dr = ImportParse.money(r.get("debit"), mu); } catch (IllegalArgumentException e) { r.error("Debit: " + e.getMessage()); }
            try { if (r.opt("credit") != null) cr = ImportParse.money(r.get("credit"), mu); } catch (IllegalArgumentException e) { r.error("Credit: " + e.getMessage()); }
            if (dr < 0 || cr < 0) r.error("Debit and credit must not be negative.");
            else if (dr > 0 && cr > 0) r.error("A line carries either a debit or a credit, not both.");
            else if (dr == 0 && cr == 0 && r.errors().size() == before) r.error("Enter a debit or a credit amount.");
        }
        return r.errors().size() > before ? null : new Parsed(r, company, date, acc.code(), dr, cr, r.opt("memo") == null ? "" : r.get("memo"));
    }

    private Draft draft(List<Parsed> g, String narration) {
        List<Draft.DraftLine> lines = new ArrayList<>();
        for (Parsed p : g) lines.add(new Draft.DraftLine(p.account(), p.debit() > 0 ? p.debit() : null, p.credit() > 0 ? p.credit() : null, p.memo()));
        return new Draft(g.get(0).company(), g.get(0).date(), EntryType.MIGRATION, EntryScope.ALL, narration, "OPENING_BALANCE", lines, null);
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        Map<String, Account> accounts = new java.util.HashMap<>();
        store.accounts().forEach(a -> accounts.put(a.code(), a));
        List<Parsed> ok = new ArrayList<>();
        for (ImportRow r : rows) { Parsed p = parse(r, accounts); if (p != null) ok.add(p); }
        for (List<Parsed> g : OpeningSupport.group(ok, p -> p.company() + "|" + p.date()).values()) {
            if (g.size() < 2) { g.get(0).row().error("A journal needs at least two lines for company code " + g.get(0).company() + " on " + g.get(0).date() + "."); continue; }
            OpeningSupport.dryRun(ledger, draft(g, "Opening balances"), g.stream().map(Parsed::row).toList());
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        Map<String, Account> accounts = new java.util.HashMap<>();
        store.accounts().forEach(a -> accounts.put(a.code(), a));
        List<Parsed> all = new ArrayList<>();
        for (ImportRow r : rows) all.add(parse(r, accounts));
        for (List<Parsed> g : OpeningSupport.group(all, p -> p.company() + "|" + p.date()).values()) {
            List<OpeningBalanceRequest.Line> lines = new ArrayList<>();
            for (Parsed p : g) lines.add(new OpeningBalanceRequest.Line(p.account(), p.debit(), p.credit(), null, null, p.memo(), null));
            var res = posting.postOpening(new OpeningBalanceRequest(g.get(0).company(), g.get(0).date(), "fi", "OPENING_BALANCE", "B" + cx.batchId() + "-" + g.get(0).company() + "-" + g.get(0).date(),
                    "Opening balances (data migration batch " + cx.batchId() + ")", null, lines, cx.user().username()));
            for (Parsed p : g) p.row().ref(res.companyCode() + ":" + res.documentNumber());
        }
    }

    @Override
    public void rollback(ImportContext cx, List<CommittedRow> rows) { OpeningSupport.reverse(posting, cx, rows, "Opening balance"); }
}
