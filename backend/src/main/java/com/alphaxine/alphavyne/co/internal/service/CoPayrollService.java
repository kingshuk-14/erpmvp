package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPayroll;
import com.alphaxine.alphavyne.co.api.PayrollCostSource;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** CO-069: the lines of a posted payroll run become cost-centre actuals. Controlling only (the ledger posting is the payroll posting). The whole transfer is refused when any line cannot be placed. */
@Service
public class CoPayrollService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final CostingService costing;
    private final OrgDirectory org;
    private final List<PayrollCostSource> sources;
    private final Clock clock;

    public CoPayrollService(RecordStores stores, ConfigApi config, CostingService costing, OrgDirectory org, List<PayrollCostSource> sources, Clock clock) { this.stores = stores; this.config = config; this.costing = costing; this.org = org; this.sources = sources; this.clock = clock; }

    private RecordStore store() { return stores.of("co"); }

    private PayrollCostSource.Run run(String payRun) {
        for (PayrollCostSource s : sources) { var r = s.postedRun(payRun); if (r.isPresent()) return r.get(); }
        throw new PlatformException.Conflict("Payroll run " + payRun + " is not available: it must exist and be posted in Human Capital (and a payroll engine must be installed; none ships).");
    }

    /** Placement of every line: cost element and cost centre, or the reason it cannot be placed. */
    public Map<String, Object> preview(String company, String payRun) {
        PayrollCostSource.Run r = run(payRun);
        List<Object> problems = new ArrayList<>();
        Map<String, long[]> cells = new TreeMap<>();
        long total = 0, excluded = 0;
        for (PayrollCostSource.Line l : r.lines()) {
            Doc m = store().find("ref." + CoPayroll.MAP, l.component() == null ? "" : l.component().trim().toUpperCase()).filter(x -> "ACTIVE".equals(x.status())).orElse(null);
            if (m == null) { problems.add(Data.mapOf("employee", l.employee(), "component", l.component(), "problem", "The component " + l.component() + " has no mapping to a cost element.")); continue; }
            if ("EXCLUDE".equals(Data.str(m.data(), "treatment"))) { excluded += l.amount(); continue; }
            if (Data.str(m.data(), "costElement") == null) { problems.add(Data.mapOf("employee", l.employee(), "component", l.component(), "problem", "The mapping of " + l.component() + " names no cost element.")); continue; }
            if (l.costCentre() == null || l.costCentre().isBlank()) { problems.add(Data.mapOf("employee", l.employee(), "component", l.component(), "problem", "The result line of employee " + l.employee() + " has no cost centre.")); continue; }
            if (!org.costCentreExists(l.costCentre())) { problems.add(Data.mapOf("employee", l.employee(), "component", l.component(), "problem", "Cost centre " + l.costCentre() + " does not exist.")); continue; }
            cells.computeIfAbsent(l.costCentre() + "|" + Data.str(m.data(), "costElement"), k -> new long[1])[0] += l.amount();
            total += l.amount();
        }
        List<Object> rows = new ArrayList<>();
        cells.forEach((k, v) -> { String[] p = k.split("\\|", 2); rows.add(Data.mapOf("costCentre", p[0], "costElement", p[1], "amount", v[0])); });
        return Data.mapOf("payRun", r.number(), "company", r.companyCode(), "currency", r.currency(), "periodEnd", r.periodEnd() == null ? null : r.periodEnd().toString(), "rows", rows, "total", total, "excluded", excluded, "problems", problems, "enabled", config.bool(CoPayroll.CFG_ENABLED, company));
    }

    public Doc beforeSave(Doc d, boolean creating) {
        String payRun = Data.str(d.data(), "payRun");
        if (creating) for (Doc o : store().list(RecordStore.Query.of(CoPayroll.TRANSFER).data("payRun", payRun).limit(100)))
            if (!"REVERSED".equals(o.status())) throw new PlatformException.Invalid("Payroll run " + payRun + " is already transferred or in transfer on " + o.number() + ".");
        return d;
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(d, by);
            case "reverse" -> reverse(d, params, by);
            default -> d;
        };
    }

    @SuppressWarnings("unchecked")
    private Doc post(Doc d, Principal by) {
        String company = d.companyCode();
        if (!config.bool(CoPayroll.CFG_ENABLED, company)) throw new PlatformException.Conflict("Payroll cost transfer is switched off (" + CoPayroll.CFG_ENABLED + ").");
        if (config.bool(CoPayroll.CFG_LABOUR_COST, company) && !config.bool(CoPayroll.CFG_WITH_LABOUR, company)) throw new PlatformException.Conflict("Project labour is already costed from timesheet hours (" + CoPayroll.CFG_LABOUR_COST + "); transferring payroll cost as well would count the same people twice in project margin. Switch one off, or accept both (" + CoPayroll.CFG_WITH_LABOUR + ", A-2177).");
        PayrollCostSource.Run r = run(Data.str(d.data(), "payRun"));
        if (!company.equals(r.companyCode())) throw new PlatformException.Invalid("Payroll run " + r.number() + " belongs to company code " + r.companyCode() + ".");
        String cur = org.companyCurrency(company).orElse(null);
        if (cur == null || !cur.equals(r.currency())) throw new PlatformException.Conflict("The payroll run is in " + r.currency() + " and the company currency is " + cur + "; nothing was transferred.");
        Map<String, Object> pv = preview(company, r.number());
        List<Object> problems = (List<Object>) pv.get("problems");
        if (!problems.isEmpty()) throw new PlatformException.Invalid(problems.stream().map(p -> Data.str((Map<String, Object>) p, "problem")).distinct().toList());
        LocalDate date = d.docDate() != null ? d.docDate() : r.periodEnd();
        if (date == null) throw new PlatformException.Invalid("Give a posting date; the run names none.");
        long total = 0;
        for (Object o : (List<Object>) pv.get("rows")) {
            Map<String, Object> row = (Map<String, Object>) o;
            costing.postTagged(Data.str(row, "costCentre"), company, date, Data.str(row, "costElement"), Data.lng(row, "amount"), cur, d.number(), "Payroll run " + r.number(), by.username(), new LinkedHashMap<>(Data.mapOf("payrollRun", r.number())));
            total += Data.lng(row, "amount");
        }
        if (total == 0) throw new PlatformException.Invalid("Nothing to transfer: every line of the run is excluded.");
        return d.put("total", total).put("currency", cur).put("transferred", pv.get("rows")).put("excluded", pv.get("excluded"));
    }

    private Doc reverse(Doc d, Map<String, Object> params, Principal by) {
        LocalDate on = LocalDate.now(clock);
        String reason = Data.str(params, "reason");
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(d.companyCode()).status("POSTED").data("source", d.number()).limit(100_000))) {
            if (Data.str(a.data(), "payrollRun") == null) continue;
            costing.postTagged(Data.str(a.data(), "costCentre"), d.companyCode(), on, Data.str(a.data(), "costElement"), -a.amount(), a.currency(), d.number() + "-REV", "Reversal of payroll cost transfer " + d.number() + ": " + reason, by.username(), new LinkedHashMap<>(Data.mapOf("payrollRunReversal", Data.str(a.data(), "payrollRun"))));
        }
        return d.put("reversalReason", reason);
    }
}
