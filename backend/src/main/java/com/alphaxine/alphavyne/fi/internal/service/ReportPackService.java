package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Per-country report packs (FI-012): a configured pack names the statements, the framework (ledger) and whether prior-year comparatives are shown. The service only
 * assembles the existing financial statements; it ships no statutory layout, schedule or disclosure text.
 */
@Service
public class ReportPackService {
    public static final List<String> STATEMENTS = List.of("INCOME_STATEMENT", "BALANCE_SHEET", "CASH_FLOW");

    public record PackInfo(String code, String name, String country, String framework, List<String> statements, boolean comparative, boolean builtIn) {}

    public record PackRun(PackInfo pack, String companyCode, String currency, LocalDate from, LocalDate to, Object incomeStatement, Object balanceSheet, Object cashFlow, List<String> labels) {}

    /** What every pack says about itself: a management pack, statutory layouts held (A-304); and, when it carries a cash-flow statement, that its mapping is not CA-reviewed. */
    public static final String MANAGEMENT_LABEL = "Management pack: management information only. Statutory layouts (Schedule III notes, statement of changes in equity) are held for chartered accountant sign-off (approval A-304).";

    /** The pack a company gets when no pack is configured for it: both statements and the cash flow, comparatives, in the framework named by the code. */
    public static final String BUILTIN_IND_AS = "MGMT-IND-AS", BUILTIN_US_GAAP = "MGMT-US-GAAP";
    private static final List<PackInfo> BUILTIN = List.of(
            new PackInfo(BUILTIN_IND_AS, "Management pack (Ind AS ledger)", null, "IND_AS", STATEMENTS, true, true),
            new PackInfo(BUILTIN_US_GAAP, "Management pack (US GAAP ledger)", null, "US_GAAP", STATEMENTS, true, true));

    private final RecordStores stores;
    private final ReportService reports;

    public ReportPackService(RecordStores stores, ReportService reports) {
        this.stores = stores;
        this.reports = reports;
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        if (s != null) for (String p : s.split(",")) if (!p.isBlank()) out.add(p.trim().toUpperCase());
        return out;
    }

    private PackInfo info(Doc d) {
        List<String> st = split(Data.str(d.data(), "statements"));
        return new PackInfo(d.number(), Data.str(d.data(), "name"), Data.str(d.data(), "country"), Data.str(d.data(), "framework"), st, !"NO".equals(Data.str(d.data(), "comparative")), false);
    }

    private boolean applies(Doc d, String company) {
        if (!"ACTIVE".equals(d.status())) return false;
        List<String> codes = split(Data.str(d.data(), "companyCodes"));
        return codes.isEmpty() || codes.contains(company.toUpperCase());
    }

    /** Active packs that apply to the company. */
    public List<PackInfo> packs(String company) {
        List<PackInfo> out = new ArrayList<>();
        for (Doc d : stores.of("fi").list(RecordStore.Query.of("ref." + FiDocTypes.REPORT_PACK).limit(200))) if (applies(d, company)) out.add(info(d));
        out.sort(java.util.Comparator.comparing(PackInfo::code));
        if (out.isEmpty()) out.addAll(BUILTIN);
        return out;
    }

    public PackRun run(String company, String code, LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give a period: from must not be after to.");
        Doc d = stores.of("fi").list(RecordStore.Query.of("ref." + FiDocTypes.REPORT_PACK).limit(200)).stream().filter(x -> x.number().equals(code)).findFirst().orElse(null);
        PackInfo p;
        if (d == null) {
            p = BUILTIN.stream().filter(b -> b.code().equals(code)).findFirst().orElseThrow(() -> new PlatformException.NotFound("Report pack " + code + " does not exist."));
            if (!packs(company).equals(BUILTIN)) throw new PlatformException.Conflict("The built-in pack " + code + " applies only to a company that has no configured pack; use one of " + packs(company).stream().map(PackInfo::code).toList() + ".");
        } else {
            if (!applies(d, company)) throw new PlatformException.Conflict("Report pack " + code + " is not active for company " + company + ".");
            p = info(d);
        }
        for (String s : p.statements()) if (!STATEMENTS.contains(s)) throw new PlatformException.Invalid("Report pack " + code + " lists an unknown statement " + s + ".");
        Ledger l = Ledger.valueOf(p.framework());
        Object is = null, bs = null, cf = null;
        String currency = null;
        if (p.statements().contains("INCOME_STATEMENT")) {
            var r = p.comparative() ? reports.comparativeIncomeStatement(company, l, from, to, from.minusYears(1), to.minusYears(1)) : reports.incomeStatement(company, l, from, to);
            is = r;
            currency = p.comparative() ? ((ReportService.ComparativeIncomeStatement) r).currency() : ((ReportService.IncomeStatement) r).currency();
        }
        if (p.statements().contains("BALANCE_SHEET")) {
            var r = p.comparative() ? reports.comparativeBalanceSheet(company, l, to, to.minusYears(1)) : reports.balanceSheet(company, l, to);
            bs = r;
            if (currency == null) currency = p.comparative() ? ((ReportService.ComparativeBalanceSheet) r).currency() : ((ReportService.BalanceSheet) r).currency();
        }
        if (p.statements().contains("CASH_FLOW")) {
            var r = reports.cashFlow(company, l, from, to);
            cf = r;
            if (currency == null) currency = r.currency();
        }
        List<String> labels = new ArrayList<>();
        labels.add(MANAGEMENT_LABEL);
        if (cf != null) labels.add(ReportService.CASH_FLOW_REVIEW_LABEL);
        return new PackRun(p, company, currency, from, to, is, bs, cf, labels);
    }

    /** One CSV of all statements in the pack: statement, line, amount (and prior when comparative). */
    public String csv(PackRun r) {
        StringBuilder b = new StringBuilder("statement,line,amount,prior\n");
        for (String l : r.labels()) row(b, "LABEL", l, null, null);
        if (r.incomeStatement() instanceof ReportService.ComparativeIncomeStatement c) for (var x : c.rows()) row(b, "INCOME_STATEMENT", x.label(), x.amount(), x.prior());
        if (r.incomeStatement() instanceof ReportService.IncomeStatement c) for (var x : c.rows()) row(b, "INCOME_STATEMENT", x.label(), x.amount(), null);
        if (r.balanceSheet() instanceof ReportService.ComparativeBalanceSheet c) {
            for (var blk : c.assets()) for (var x : blk.lines()) row(b, "BALANCE_SHEET", x.label(), x.amount(), x.prior());
            for (var blk : c.equityLiab()) for (var x : blk.lines()) row(b, "BALANCE_SHEET", x.label(), x.amount(), x.prior());
        }
        if (r.balanceSheet() instanceof ReportService.BalanceSheet c) {
            for (var blk : c.assets()) for (var x : blk.lines()) row(b, "BALANCE_SHEET", x.label(), x.amount(), null);
            for (var blk : c.equityLiab()) for (var x : blk.lines()) row(b, "BALANCE_SHEET", x.label(), x.amount(), null);
        }
        if (r.cashFlow() instanceof ReportService.CashFlow c) for (var x : c.rows()) row(b, "CASH_FLOW", x.label(), x.amount(), null);
        return b.toString();
    }

    private static void row(StringBuilder b, String st, String label, Long amount, Long prior) {
        b.append(st).append(',').append('"').append(label == null ? "" : label.replace("\"", "\"\"")).append('"').append(',').append(amount == null ? "" : amount).append(',').append(prior == null ? "" : prior).append('\n');
    }
}
