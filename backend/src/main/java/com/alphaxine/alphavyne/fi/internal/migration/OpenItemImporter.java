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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Open accounts receivable / payable at cut-over, one row per open invoice or credit. Each (company, AP|AR, currency, posting date) becomes one OPENING document:
 * the open items on the control account with the business partner, offset by one line per clearing account (the migration clearing account that the GL opening
 * balances also carry). The posting date becomes the item date: give the original document date to keep the ageing, provided the fiscal period exists and is open.
 */
@Component
public class OpenItemImporter implements ImportHandler {
    private final LedgerService ledger;
    private final LedgerStore store;
    private final PostingApi posting;
    private final OrgDirectory org;
    private final MasterDataDirectory md;

    public OpenItemImporter(LedgerService ledger, LedgerStore store, PostingApi posting, OrgDirectory org, MasterDataDirectory md) {
        this.ledger = ledger;
        this.store = store;
        this.posting = posting;
        this.org = org;
        this.md = md;
    }

    @Override public String code() { return "OPEN_ITEM"; }

    @Override public String module() { return "fi"; }

    @Override public String title() { return "Open items (AP / AR)"; }

    @Override public String description() {
        return "Open vendor invoices (AP) and customer invoices (AR) at cut-over. The partner is a partner number or a legacy id imported with BUSINESS_PARTNER. Positive amounts are invoices, negative amounts are credit memos or advances. "
                + "Items are offset against a clearing account you name. Rolling a batch back reverses the documents, unless an item has already been cleared by a payment.";
    }

    @Override public int order() { return 75; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("companyCode", "Company code", "A company code set up in Finance", "C100"),
                ImportColumn.req("kind", "Kind", "AR (customer invoices) or AP (vendor invoices)", "AR"),
                ImportColumn.req("partner", "Partner", "Business partner number, or the legacy id used in the BUSINESS_PARTNER import", "CUST-0001"),
                ImportColumn.req("documentNo", "Document number", "The invoice number in the old system (unique per partner)", "INV-2026-0042"),
                ImportColumn.req("postingDate", "Posting date", "YYYY-MM-DD, becomes the item date; the fiscal period must exist and be open", "2026-03-15"),
                ImportColumn.req("amount", "Amount", "Major units, positive = invoice, negative = credit memo", "118000.00"),
                ImportColumn.req("reconAccount", "Control account", "The AR or AP reconciliation account (see the chart of accounts)", "150100"),
                ImportColumn.req("offsetAccount", "Clearing account", "The migration clearing account that takes the other side", "399999"),
                ImportColumn.opt("currency", "Currency", "ISO code; empty = the company's local currency", "INR"),
                ImportColumn.opt("memo", "Memo", "Line text", "Opening open item"));
    }

    @Override public List<String> keyColumns() { return List.of("companyCode", "kind", "partner", "documentNo"); }

    @Override public String permission() { return FiPermissions.OPEN_ITEM_IMPORT; }

    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.REVERSE; }

    @Override public boolean atomicBatch() { return true; }

    private record Item(ImportRow row, String company, String kind, String partner, LocalDate date, String currency, long amount, String recon, String offset, String text) {
        boolean ar() { return "AR".equals(kind); }

        /** Signed debit-positive amount of the control-account line. */
        long controlSigned() { return ar() ? amount : -amount; }
    }

    private Item parse(ImportContext cx, ImportRow r, Map<String, Account> accounts) {
        int before = r.errors().size();
        String company = r.get("companyCode"), kind = r.get("kind").toUpperCase(java.util.Locale.ROOT);
        String local = org.companyCurrency(company).orElse(null);
        if (local == null) r.error("Company code " + company + " does not exist or is inactive in the organisation structure.");
        if (!kind.equals("AR") && !kind.equals("AP")) r.error("Kind must be AR or AP.");
        if (r.opt("currency") != null) { try { ImportParse.currency(r.get("currency")); } catch (IllegalArgumentException e) { r.error("Currency: " + e.getMessage()); } }
        String ccy = r.opt("currency") == null ? local : r.get("currency");
        int mu = ccy == null ? -1 : md.currencyMinorUnits(ccy).orElse(-1);
        if (ccy != null && mu < 0) r.error("Currency " + ccy + " does not exist.");
        LocalDate date = null;
        try { date = ImportParse.dateBetween(r.get("postingDate"), java.time.LocalDate.of(1990, 1, 1), java.time.LocalDate.of(2100, 12, 31)); } catch (IllegalArgumentException e) { r.error("Posting date: " + e.getMessage()); }
        long amount = 0;
        if (mu >= 0) {
            try { amount = ImportParse.money(r.get("amount"), mu); if (amount == 0) r.error("Amount must not be zero."); } catch (IllegalArgumentException e) { r.error("Amount: " + e.getMessage()); }
        }
        String partner = cx.resolve("BUSINESS_PARTNER", r.get("partner")).orElse(r.get("partner"));
        String role = kind.equals("AR") ? "CUSTOMER" : "VENDOR";
        if (!md.businessPartnerHasRole(partner, role)) r.error("Partner " + r.get("partner") + " is not a known " + role.toLowerCase() + ": import it first (BUSINESS_PARTNER, committed) or use its partner number.");
        Account recon = accounts.get(r.get("reconAccount")), off = accounts.get(r.get("offsetAccount"));
        if (recon == null) r.error("Control account " + r.get("reconAccount") + " does not exist.");
        else if (recon.reconType() == null || !recon.reconType().equals(kind)) r.error("Account " + recon.code() + " is not an " + kind + " control account.");
        if (off == null) r.error("Clearing account " + r.get("offsetAccount") + " does not exist.");
        else if (off.reconType() != null) r.error("The clearing account must not be an AR / AP control account.");
        if (r.errors().size() > before) return null;
        return new Item(r, company, kind, partner, date, ccy.equals(local) ? "" : ccy, amount, recon.code(), off.code(), r.get("documentNo") + (r.opt("memo") == null ? "" : " " + r.get("memo")));
    }

    private static String groupKey(Item i) { return i.company() + "|" + i.kind() + "|" + i.currency() + "|" + i.date(); }

    /** Control lines first, one per item (so "Line n" is the n-th row), then one offset line per clearing account. */
    private List<Draft.DraftLine> lines(List<Item> g) {
        List<Draft.DraftLine> out = new ArrayList<>();
        Map<String, Long> offsets = new LinkedHashMap<>();
        for (Item i : g) {
            long s = i.controlSigned();
            out.add(new Draft.DraftLine(i.recon(), s > 0 ? s : null, s < 0 ? -s : null, i.text(), i.currency().isEmpty() ? null : i.currency(), null, i.partner()));
            offsets.merge(i.offset(), s, Long::sum);
        }
        offsets.forEach((acc, s) -> { if (s != 0) out.add(new Draft.DraftLine(acc, s < 0 ? -s : null, s > 0 ? s : null, "Open items clearing", g.get(0).currency().isEmpty() ? null : g.get(0).currency(), null, null)); });
        return out;
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        Map<String, Account> accounts = new java.util.HashMap<>();
        store.accounts().forEach(a -> accounts.put(a.code(), a));
        List<Item> ok = new ArrayList<>();
        for (ImportRow r : rows) { Item i = parse(cx, r, accounts); if (i != null) ok.add(i); }
        for (List<Item> g : OpeningSupport.group(ok, OpenItemImporter::groupKey).values()) {
            Draft d = new Draft(g.get(0).company(), g.get(0).date(), EntryType.MIGRATION, EntryScope.ALL, "Open items " + g.get(0).kind(), "OPEN_ITEM", lines(g), null);
            OpeningSupport.dryRun(ledger, d, g.stream().map(Item::row).toList());
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        Map<String, Account> accounts = new java.util.HashMap<>();
        store.accounts().forEach(a -> accounts.put(a.code(), a));
        List<Item> all = new ArrayList<>();
        for (ImportRow r : rows) all.add(parse(cx, r, accounts));
        for (List<Item> g : OpeningSupport.group(all, OpenItemImporter::groupKey).values()) {
            List<OpeningBalanceRequest.Line> out = new ArrayList<>();
            for (Draft.DraftLine l : lines(g)) out.add(new OpeningBalanceRequest.Line(l.account(), l.debitOrZero(), l.creditOrZero(), l.currency(), null, l.memo(), l.partner()));
            Item first = g.get(0);
            var res = posting.postOpening(new OpeningBalanceRequest(first.company(), first.date(), "fi", "OPEN_ITEM", "B" + cx.batchId() + "-" + first.company() + "-" + first.kind() + "-" + (first.currency().isEmpty() ? "LOCAL" : first.currency()) + "-" + first.date(),
                    "Open items " + first.kind() + " (data migration batch " + cx.batchId() + ")", null, out, cx.user().username()));
            for (Item i : g) i.row().ref(res.companyCode() + ":" + res.documentNumber());
        }
    }

    @Override
    public void rollback(ImportContext cx, List<CommittedRow> rows) { OpeningSupport.reverse(posting, cx, rows, "Open items"); }
}
