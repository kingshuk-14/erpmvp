package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiMigrationPermissions;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.service.AssetService;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.SubledgerStore;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.CsvTable;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Data-migration reconciliation (WP-15). After the opening balances and open items are loaded, this compares what the LEGACY system said with what the new system holds, and records the
 * result as an immutable snapshot that the controller signs off:
 * <ol>
 * <li>the legacy trial balance (optionally with the account mapping) against the ledger balance of every account at the cut-over date, with the difference per account;</li>
 * <li>the AR and AP control totals: legacy total, ledger control accounts and the sub-ledger open items must all agree;</li>
 * <li>the legacy fixed-asset register against the ledger asset accounts and, when assets exist in the sub-ledger, against the fixed-asset register.</li>
 * </ol>
 * Nothing is tolerated silently: amounts are compared in minor units with no tolerance, a row that cannot be read goes to the reject list with its reason and counts as a difference, and a run
 * with differences can be signed off only with a written explanation. The person who ran a reconciliation cannot sign it off. The service posts nothing and changes no balance.
 */
@Service
public class MigrationReconService {
    public static final int MAX_ROWS = 20_000, MAX_BYTES = 8_000_000;
    public static final LocalDate EARLIEST = LocalDate.of(1950, 1, 1);
    private static final LocalDate LEDGER_FROM = LocalDate.of(1990, 1, 1);
    public static final String TB = "trial-balance", CONTROLS = "control-totals", ASSETS = "asset-register";

    public record RunRequest(String companyCode, String cutOverDate, String trialBalanceCsv, String controlTotalsCsv, String assetRegisterCsv) {}

    public record RunView(long id, String companyCode, String cutOverDate, String status, int differences, String reportHash, boolean hashValid, String createdBy, String createdAt,
                          String signedBy, String signedAt, String signNote, String secondSignedBy, String secondSignedAt, String secondSignNote, boolean goLiveReady, Map<String, Object> report) {}

    public record SignRequest(String reportHash, String note) {}

    public record CsvFile(String filename, String csv) {}

    private final MigrationReconStore store;
    private final LedgerStore ledger;
    private final SubledgerStore sub;
    private final AssetService assets;
    private final MasterDataDirectory md;
    private final AuditLog audit;
    private final Clock clock;

    public MigrationReconService(MigrationReconStore store, LedgerStore ledger, SubledgerStore sub, AssetService assets, MasterDataDirectory md, AuditLog audit, Clock clock) {
        this.store = store;
        this.ledger = ledger;
        this.sub = sub;
        this.assets = assets;
        this.md = md;
        this.audit = audit;
        this.clock = clock;
    }

    private static void need(Principal p, String permission) {
        if (p == null || !p.has(permission)) throw new PlatformException.Forbidden("Your roles do not include " + permission + ".");
    }

    // ---- templates ---------------------------------------------------------------------------------------------------------

    private static final Map<String, List<String>> HEADERS = Map.of(
            TB, List.of("legacyAccount", "account", "name", "debit", "credit"),
            CONTROLS, List.of("kind", "legacyTotal"),
            ASSETS, List.of("assetNo", "assetClass", "description", "acquisitionDate", "cost", "accumulatedDepreciation", "wdv", "costAccount", "depreciationAccount"));
    private static final Map<String, List<String>> EXAMPLES = Map.of(
            TB, List.of("1001", "160200", "Bank (fictional)", "5000.50", ""),
            CONTROLS, List.of("AR", "118000.00"),
            ASSETS, List.of("FA-0001", "MACH", "Lathe (fictional)", "2019-04-01", "1000000.00", "400000.00", "600000.00", "110100", "110190"));

    /** The extract layout the legacy export must follow, one file per section (the importers' own templates are at /api/migration/importers/{code}/template). */
    public CsvFile template(String kind, boolean examples, Principal by) {
        need(by, FiMigrationPermissions.RECON_READ);
        List<String> h = HEADERS.get(kind);
        if (h == null) throw new PlatformException.NotFound("Unknown extract '" + kind + "'. Known: " + new java.util.TreeSet<>(HEADERS.keySet()) + ".");
        StringBuilder sb = new StringBuilder(CsvTable.line(h));
        if (examples) sb.append(CsvTable.line(EXAMPLES.get(kind)));
        return new CsvFile(kind + "-template.csv", sb.toString());
    }

    // ---- run ---------------------------------------------------------------------------------------------------------------

    private record Reject(String section, int row, String reason, String values) {}

    private final class Run {
        final String company, currency;
        final LocalDate cutOver;
        final int minor;
        final Map<String, Account> coa = new HashMap<>();
        final Set<String> assigned;
        final Map<String, LedgerStore.Balance> bal;
        final List<Reject> rejects = new ArrayList<>();
        int differences;

        Run(Company co, LocalDate cutOver, int minor) {
            this.company = co.code();
            this.currency = co.localCurrency();
            this.cutOver = cutOver;
            this.minor = minor;
            ledger.accounts().forEach(a -> coa.put(a.code(), a));
            this.assigned = ledger.assignedAccounts(company);
            this.bal = ledger.balances(company, Ledger.IND_AS, LEDGER_FROM, cutOver);
        }

        long ledgerNet(String account) {
            LedgerStore.Balance b = bal.get(account);
            return b == null ? 0 : b.debit() - b.credit();
        }

        String name(String account) { Account a = coa.get(account); return a == null ? "" : a.name(); }

        void reject(String section, int row, String reason, List<String> cells) { rejects.add(new Reject(section, row, reason, String.join("|", cells))); }
    }

    private static Map<String, Integer> header(String section, String csv, List<String> required, List<List<String>> table) {
        if (csv.length() > MAX_BYTES) throw new PlatformException.BadRequest("The " + section + " file is larger than " + MAX_BYTES / 1_000_000 + " MB.");
        if (table.size() - 1 > MAX_ROWS) throw new PlatformException.BadRequest("The " + section + " file has more than " + MAX_ROWS + " rows.");
        Map<String, Integer> idx = new HashMap<>();
        List<String> head = table.get(0);
        for (int i = 0; i < head.size(); i++) idx.putIfAbsent(CsvTable.norm(head.get(i)), i);
        List<String> missing = required.stream().filter(c -> !idx.containsKey(CsvTable.norm(c))).toList();
        if (!missing.isEmpty()) throw new PlatformException.BadRequest("The " + section + " file lacks the column(s) " + missing + ". Download the template for the layout.");
        return idx;
    }

    private static String cell(List<String> row, Map<String, Integer> idx, String col) {
        Integer i = idx.get(CsvTable.norm(col));
        return i == null || i >= row.size() ? "" : row.get(i).trim();
    }

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) out.put((String) kv[i], kv[i + 1]);
        return out;
    }

    @Transactional
    public RunView run(RunRequest q, Principal by) {
        need(by, FiMigrationPermissions.RECON_RUN);
        if (q == null || q.companyCode() == null) throw new PlatformException.BadRequest("The company code is required.");
        Company co = ledger.company(q.companyCode()).orElseThrow(() -> new PlatformException.NotFound("Company code " + q.companyCode() + " is not set up in Finance."));
        LocalDate cut;
        try { cut = ImportParse.dateBetween(q.cutOverDate(), EARLIEST, LocalDate.of(2100, 12, 31)); } catch (RuntimeException e) { throw new PlatformException.BadRequest("Cut-over date: " + e.getMessage()); }
        if (q.trialBalanceCsv() == null || q.trialBalanceCsv().isBlank()) throw new PlatformException.BadRequest("The legacy trial balance is required.");
        int minor = md.currencyMinorUnits(co.localCurrency()).orElseThrow(() -> new PlatformException.Invalid("Currency " + co.localCurrency() + " is not in the currency master."));
        Run r = new Run(co, cut, minor);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("companyCode", r.company);
        report.put("currency", r.currency);
        report.put("minorUnits", minor);
        report.put("cutOverDate", cut.toString());
        report.put("basis", "Ledger balance per account of all posted entries up to and including the cut-over date (Ind AS ledger), compared with no tolerance in minor units. Debit minus credit.");
        report.put("generatedAt", Instant.now(clock).truncatedTo(ChronoUnit.MICROS).toString());
        Map<String, Long> legacyNetByNewAccount = new TreeMap<>();
        report.put("trialBalance", trialBalance(r, q.trialBalanceCsv(), legacyNetByNewAccount));
        report.put("controls", controls(r, q.controlTotalsCsv(), legacyNetByNewAccount));
        report.put("assets", q.assetRegisterCsv() == null || q.assetRegisterCsv().isBlank() ? m("supplied", false) : assetSection(r, q.assetRegisterCsv()));
        List<Map<String, Object>> rej = new ArrayList<>();
        for (Reject x : r.rejects) rej.add(m("section", x.section(), "row", x.row(), "reason", x.reason(), "values", x.values()));
        report.put("rejects", rej);
        r.differences += r.rejects.size();
        report.put("differences", r.differences);

        String hash = hash(report);
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        long id = store.insert(new MigrationReconStore.Run(0, r.company, cut, MigrationReconStore.OPEN, r.differences, report, hash, by.username(), now, null, null, null));
        audit.record(AuditEvent.of(by.username(), "fi", "MIGRATION_RECON_RUN", "MIGRATION_RECON", String.valueOf(id)).withDetail("company " + r.company + ", cut-over " + cut + ", " + r.differences + " difference(s), hash " + hash));
        return view(store.find(id).orElseThrow());
    }

    private Map<String, Object> trialBalance(Run r, String csv, Map<String, Long> legacyNet) {
        List<List<String>> t = CsvTable.parse(csv);
        if (t.size() < 2) throw new PlatformException.BadRequest("The legacy trial balance needs a header row and at least one data row.");
        Map<String, Integer> idx = header("trial balance", csv, List.of("legacyAccount"), t);
        if (!idx.containsKey("debit") && !idx.containsKey("credit")) throw new PlatformException.BadRequest("The trial balance file needs a debit and/or a credit column.");
        Map<String, List<String>> legacyOf = new TreeMap<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        long ld = 0, lc = 0;
        for (int i = 1; i < t.size(); i++) {
            List<String> row = t.get(i);
            String legacy = cell(row, idx, "legacyAccount"), account = cell(row, idx, "account");
            if (account.isEmpty()) account = legacy;
            if (legacy.isEmpty()) { r.reject(TB, i + 1, "The legacy account is empty.", row); continue; }
            if (!seen.add(legacy)) { r.reject(TB, i + 1, "Legacy account " + legacy + " appears twice: a trial balance has one line per account.", row); continue; }
            long dr = 0, cr = 0;
            try {
                if (!cell(row, idx, "debit").isEmpty()) dr = ImportParse.nonNegativeMoney(cell(row, idx, "debit"), r.minor);
                if (!cell(row, idx, "credit").isEmpty()) cr = ImportParse.nonNegativeMoney(cell(row, idx, "credit"), r.minor);
            } catch (RuntimeException e) { r.reject(TB, i + 1, e.getMessage(), row); continue; }
            if (dr > 0 && cr > 0) { r.reject(TB, i + 1, "A line carries either a debit or a credit, not both (net it in the extract).", row); continue; }
            ld += dr;
            lc += cr;
            legacyNet.merge(account, dr - cr, Long::sum);
            legacyOf.computeIfAbsent(account, k -> new ArrayList<>()).add(legacy);
        }
        Set<String> accounts = new java.util.TreeSet<>(legacyNet.keySet());
        r.bal.forEach((a, b) -> { if (b.debit() != b.credit()) accounts.add(a); });
        List<Map<String, Object>> rows = new ArrayList<>();
        int diff = 0;
        for (String a : accounts) {
            long legacy = legacyNet.getOrDefault(a, 0L), led = r.ledgerNet(a);
            String status = legacy == led ? "OK" : !r.coa.containsKey(a) ? "UNKNOWN_ACCOUNT" : !legacyNet.containsKey(a) ? "NOT_IN_LEGACY" : !r.assigned.contains(a) ? "NOT_ASSIGNED" : "DIFFERENCE";
            if (!status.equals("OK")) diff++;
            rows.add(m("account", a, "name", r.name(a), "legacyAccounts", legacyOf.getOrDefault(a, List.of()), "legacyNet", legacy, "ledgerNet", led, "difference", led - legacy, "status", status));
        }
        boolean balanced = ld == lc;
        if (!balanced) diff++;
        r.differences += diff;
        return m("legacyDebit", ld, "legacyCredit", lc, "legacyBalanced", balanced, "accounts", rows.size(), "differences", diff, "rows", rows);
    }

    private List<Map<String, Object>> controls(Run r, String csv, Map<String, Long> legacyNet) {
        Map<String, Long> given = new HashMap<>();
        if (csv != null && !csv.isBlank()) {
            List<List<String>> t = CsvTable.parse(csv);
            if (t.size() < 2) throw new PlatformException.BadRequest("The control totals file needs a header row and at least one data row.");
            Map<String, Integer> idx = header("control totals", csv, List.of("kind", "legacyTotal"), t);
            for (int i = 1; i < t.size(); i++) {
                List<String> row = t.get(i);
                String kind = cell(row, idx, "kind").toUpperCase(java.util.Locale.ROOT);
                if (!kind.equals("AR") && !kind.equals("AP")) { r.reject(CONTROLS, i + 1, "Kind must be AR or AP.", row); continue; }
                if (given.containsKey(kind)) { r.reject(CONTROLS, i + 1, "Kind " + kind + " appears twice.", row); continue; }
                try { given.put(kind, ImportParse.money(cell(row, idx, "legacyTotal"), r.minor)); } catch (RuntimeException e) { r.reject(CONTROLS, i + 1, "Legacy total: " + e.getMessage(), row); }
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (String kind : List.of("AR", "AP")) {
            int sign = kind.equals("AR") ? 1 : -1;   // natural balance: receivables are debit balances, payables credit balances
            List<String> recon = r.coa.values().stream().filter(a -> kind.equals(a.reconType())).map(Account::code).sorted().toList();
            long gl = 0, fromTb = 0;
            for (String a : recon) { gl += sign * r.ledgerNet(a); fromTb += sign * legacyNet.getOrDefault(a, 0L); }
            boolean explicit = given.containsKey(kind);
            long legacy = explicit ? given.get(kind) : fromTb;
            long subledger = 0;
            int items = 0;
            for (OpenItem i : sub.items(r.company, kind, null, true)) {
                if (i.itemDate().isAfter(r.cutOver)) continue;
                subledger += i.residualLocal();
                items++;
            }
            long legacyVsGl = gl - legacy, glVsSub = gl - subledger;
            int diff = (legacyVsGl != 0 ? 1 : 0) + (glVsSub != 0 ? 1 : 0);
            r.differences += diff;
            out.add(m("kind", kind, "reconAccounts", recon, "legacyTotal", legacy, "legacySource", explicit ? "CONTROL_FILE" : "TRIAL_BALANCE", "ledgerTotal", gl, "subledgerOpenItems", subledger, "openItemCount", items,
                    "ledgerMinusLegacy", legacyVsGl, "ledgerMinusSubledger", glVsSub, "differences", diff, "status", diff == 0 ? "OK" : "DIFFERENCE"));
        }
        return out;
    }

    private Map<String, Object> assetSection(Run r, String csv) {
        List<List<String>> t = CsvTable.parse(csv);
        if (t.size() < 2) throw new PlatformException.BadRequest("The asset register file needs a header row and at least one data row.");
        Map<String, Integer> idx = header("asset register", csv, List.of("assetNo", "acquisitionDate", "cost", "accumulatedDepreciation", "wdv", "costAccount", "depreciationAccount"), t);
        java.util.Set<String> seen = new java.util.HashSet<>();
        Map<String, Long> expectedNet = new TreeMap<>();
        long cost = 0, acc = 0, wdv = 0;
        int count = 0;
        for (int i = 1; i < t.size(); i++) {
            List<String> row = t.get(i);
            String no = cell(row, idx, "assetNo"), ca = cell(row, idx, "costAccount"), da = cell(row, idx, "depreciationAccount");
            if (no.isEmpty()) { r.reject(ASSETS, i + 1, "The asset number is empty.", row); continue; }
            if (!seen.add(no)) { r.reject(ASSETS, i + 1, "Asset " + no + " appears twice.", row); continue; }
            long c, a, w;
            try {
                ImportParse.dateBetween(cell(row, idx, "acquisitionDate"), EARLIEST, r.cutOver);
                c = ImportParse.nonNegativeMoney(cell(row, idx, "cost"), r.minor);
                a = ImportParse.nonNegativeMoney(cell(row, idx, "accumulatedDepreciation"), r.minor);
                w = ImportParse.nonNegativeMoney(cell(row, idx, "wdv"), r.minor);
            } catch (RuntimeException e) { r.reject(ASSETS, i + 1, e.getMessage(), row); continue; }
            if (c - a != w) { r.reject(ASSETS, i + 1, "The written-down value " + w + " is not cost " + c + " minus accumulated depreciation " + a + " (minor units).", row); continue; }
            if (!r.coa.containsKey(ca) || !r.coa.containsKey(da)) { r.reject(ASSETS, i + 1, "Cost account " + ca + " or depreciation account " + da + " is not in the chart of accounts.", row); continue; }
            count++;
            cost += c;
            acc += a;
            wdv += w;
            expectedNet.merge(ca, c, Long::sum);
            expectedNet.merge(da, -a, Long::sum);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        int diff = 0;
        for (var e : expectedNet.entrySet()) {
            long led = r.ledgerNet(e.getKey());
            String status = led == e.getValue() ? "OK" : "DIFFERENCE";
            if (!status.equals("OK")) diff++;
            rows.add(m("account", e.getKey(), "name", r.name(e.getKey()), "legacyNet", e.getValue(), "ledgerNet", led, "difference", led - e.getValue(), "status", status));
        }
        AssetService.Register reg = assets.register(r.company, "ACTIVE");
        boolean comparable = !reg.rows().isEmpty();
        boolean regOk = reg.totalCost() == cost && reg.totalAccumulated() == acc && reg.totalNetBookValue() == wdv;
        if (comparable && !regOk) diff++;
        r.differences += diff;
        return m("supplied", true, "assetCount", count, "legacyCost", cost, "legacyAccumulatedDepreciation", acc, "legacyWdv", wdv, "differences", diff, "rows", rows,
                "register", m("comparable", comparable, "assetCount", reg.rows().size(), "cost", reg.totalCost(), "accumulatedDepreciation", reg.totalAccumulated(), "netBookValue", reg.totalNetBookValue(), "matchesLegacy", comparable ? regOk : null,
                        "note", comparable ? "Compared with the fixed-asset register (ACTIVE assets, revaluation included in cost)." : "No assets in the fixed-asset register: the legacy asset register is held as the supporting schedule of the ledger asset accounts (no asset importer exists, see approval A-804)."));
    }

    // ---- sign-off ----------------------------------------------------------------------------------------------------------

    @Transactional
    public RunView signOff(long id, SignRequest q, Principal by) {
        need(by, FiMigrationPermissions.RECON_SIGNOFF);
        MigrationReconStore.Run run = store.find(id).orElseThrow(() -> new PlatformException.NotFound("Reconciliation run " + id + " does not exist."));
        if (!MigrationReconStore.OPEN.equals(run.status())) throw new PlatformException.Conflict("Run " + id + " is " + run.status() + "; only an OPEN run can be signed off.");
        if (run.createdBy().equals(by.username())) throw new PlatformException.Forbidden("You ran this reconciliation; a different controller must sign it off.");
        if (q == null || q.reportHash() == null || !q.reportHash().equals(run.reportHash())) throw new PlatformException.Conflict("The report hash does not match: open the report and sign off the exact report you reviewed.");
        if (!hash(run.report()).equals(run.reportHash())) throw new PlatformException.Conflict("The stored report no longer matches its hash; do not sign off. Run the reconciliation again.");
        String note = q.note() == null ? "" : q.note().trim();
        if (run.differences() > 0 && note.length() < 10) throw new PlatformException.Invalid("This run has " + run.differences() + " difference(s): explain each in a note of at least 10 characters before signing off.");
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (!store.sign(id, by.username(), now, note.isEmpty() ? null : note)) throw new PlatformException.Conflict("Run " + id + " was signed off by someone else a moment ago.");
        audit.record(AuditEvent.of(by.username(), "fi", "MIGRATION_RECON_SIGNED_OFF", "MIGRATION_RECON", String.valueOf(id))
                .withDetail("company " + run.companyCode() + ", " + run.differences() + " difference(s) accepted" + (note.isEmpty() ? "" : ": " + note)));
        return view(store.find(id).orElseThrow());
    }

    /** Second signature of a run that has differences (A-812). No single-person exception: a different person with its own permission and a written explanation. */
    @Transactional
    public RunView countersign(long id, SignRequest q, Principal by) {
        need(by, FiMigrationPermissions.RECON_SIGNOFF_DIFFERENCE);
        MigrationReconStore.Run run = store.find(id).orElseThrow(() -> new PlatformException.NotFound("Reconciliation run " + id + " does not exist."));
        if (!MigrationReconStore.SIGNED_OFF.equals(run.status())) throw new PlatformException.Conflict("Run " + id + " is " + run.status() + "; only a signed-off run can be countersigned.");
        if (run.differences() == 0) throw new PlatformException.Conflict("Run " + id + " has no differences; no countersignature is needed.");
        if (store.second(id).isPresent()) throw new PlatformException.Conflict("Run " + id + " is already countersigned.");
        if (run.createdBy().equals(by.username())) throw new PlatformException.Forbidden("You ran this reconciliation; a different person must countersign it.");
        if (by.username().equals(run.signedBy())) throw new PlatformException.Forbidden("You signed this run off; a second, different person must countersign it.");
        if (q == null || q.reportHash() == null || !q.reportHash().equals(run.reportHash())) throw new PlatformException.Conflict("The report hash does not match: countersign the exact report you reviewed.");
        if (!hash(run.report()).equals(run.reportHash())) throw new PlatformException.Conflict("The stored report no longer matches its hash; do not countersign. Run the reconciliation again.");
        String note = q.note() == null ? "" : q.note().trim();
        if (note.length() < 10) throw new PlatformException.Invalid("Explain why the " + run.differences() + " difference(s) are accepted, in a note of at least 10 characters.");
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (!store.secondSign(id, by.username(), now, note)) throw new PlatformException.Conflict("Run " + id + " was countersigned a moment ago.");
        audit.record(AuditEvent.of(by.username(), "fi", "MIGRATION_RECON_COUNTERSIGNED", "MIGRATION_RECON", String.valueOf(id))
                .withDetail("company " + run.companyCode() + ", " + run.differences() + " difference(s) accepted: " + note));
        return view(store.find(id).orElseThrow());
    }

    // ---- reading -----------------------------------------------------------------------------------------------------------

    public List<RunView> runs(String company, int limit, Principal by) {
        need(by, FiMigrationPermissions.RECON_READ);
        return store.list(company == null || company.isBlank() ? null : company, Math.max(1, Math.min(limit, 200))).stream().map(this::summary).toList();
    }

    public RunView get(long id, Principal by) {
        need(by, FiMigrationPermissions.RECON_READ);
        return view(store.find(id).orElseThrow(() -> new PlatformException.NotFound("Reconciliation run " + id + " does not exist.")));
    }

    /** The current sign-off of a company (null body when there is none): what a go-live gate or an auditor asks. */
    public RunView currentSignOff(String company, Principal by) {
        need(by, FiMigrationPermissions.RECON_READ);
        return store.currentSignOff(company).map(this::summary).orElse(null);
    }

    public CsvFile csv(long id, String what, Principal by) {
        need(by, FiMigrationPermissions.RECON_READ);
        MigrationReconStore.Run run = store.find(id).orElseThrow(() -> new PlatformException.NotFound("Reconciliation run " + id + " does not exist."));
        StringBuilder sb = new StringBuilder();
        if ("rejects".equals(what)) {
            sb.append(CsvTable.line(List.of("section", "row", "reason", "values")));
            for (Object o : list(run.report().get("rejects"))) {
                Map<?, ?> x = (Map<?, ?>) o;
                sb.append(CsvTable.line(List.of(String.valueOf(x.get("section")), String.valueOf(x.get("row")), String.valueOf(x.get("reason")), String.valueOf(x.get("values")))));
            }
        } else if ("differences".equals(what)) {
            sb.append(CsvTable.line(List.of("section", "key", "legacy", "ledger_or_subledger", "difference", "status")));
            Map<?, ?> tb = (Map<?, ?>) run.report().get("trialBalance");
            for (Object o : list(tb.get("rows"))) {
                Map<?, ?> x = (Map<?, ?>) o;
                if (!"OK".equals(x.get("status"))) sb.append(CsvTable.line(List.of("trial-balance", x.get("account") + " " + x.get("name"), String.valueOf(x.get("legacyNet")), String.valueOf(x.get("ledgerNet")), String.valueOf(x.get("difference")), String.valueOf(x.get("status")))));
            }
            for (Object o : list(run.report().get("controls"))) {
                Map<?, ?> x = (Map<?, ?>) o;
                if (!"OK".equals(x.get("status"))) sb.append(CsvTable.line(List.of("control-totals", String.valueOf(x.get("kind")), String.valueOf(x.get("legacyTotal")), x.get("ledgerTotal") + " / " + x.get("subledgerOpenItems"), x.get("ledgerMinusLegacy") + " / " + x.get("ledgerMinusSubledger"), String.valueOf(x.get("status")))));
            }
            if (run.report().get("assets") instanceof Map<?, ?> as) {
                for (Object o : list(as.get("rows"))) {
                    Map<?, ?> x = (Map<?, ?>) o;
                    if (!"OK".equals(x.get("status"))) sb.append(CsvTable.line(List.of("asset-register", x.get("account") + " " + x.get("name"), String.valueOf(x.get("legacyNet")), String.valueOf(x.get("ledgerNet")), String.valueOf(x.get("difference")), String.valueOf(x.get("status")))));
                }
            }
        } else throw new PlatformException.NotFound("Unknown download '" + what + "'. Known: rejects, differences.");
        return new CsvFile("migration-recon-" + id + "-" + what + ".csv", sb.toString());
    }

    private static List<?> list(Object o) { return o instanceof List<?> l ? l : List.of(); }

    private RunView summary(MigrationReconStore.Run r) { return toView(r, Map.of()); }

    private RunView view(MigrationReconStore.Run r) { return toView(r, r.report()); }

    /** A run opens the go-live gate when it is signed off and either has no differences or has been countersigned (A-812). */
    static boolean ready(MigrationReconStore.Run r, boolean countersigned) {
        return MigrationReconStore.SIGNED_OFF.equals(r.status()) && (r.differences() == 0 || countersigned);
    }

    private RunView toView(MigrationReconStore.Run r, Map<String, Object> report) {
        Optional<MigrationReconStore.Second> sec = store.second(r.id());
        return new RunView(r.id(), r.companyCode(), r.cutOverDate().toString(), r.status(), r.differences(), r.reportHash(), hash(r.report()).equals(r.reportHash()), r.createdBy(), r.createdAt().toString(),
                r.signedBy(), r.signedAt() == null ? null : r.signedAt().toString(), r.signNote(), sec.map(MigrationReconStore.Second::by).orElse(null),
                sec.map(x -> x.at().toString()).orElse(null), sec.map(MigrationReconStore.Second::note).orElse(null), ready(r, sec.isPresent()), report);
    }

    // ---- canonical hash ----------------------------------------------------------------------------------------------------

    private static Object canonical(Object v) {
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new TreeMap<>();
            m.forEach((k, x) -> out.put(String.valueOf(k), canonical(x)));
            return out;
        }
        if (v instanceof List<?> l) return l.stream().map(MigrationReconService::canonical).toList();
        return v;
    }

    static String hash(Map<String, Object> report) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Json.write(canonical(report)).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
