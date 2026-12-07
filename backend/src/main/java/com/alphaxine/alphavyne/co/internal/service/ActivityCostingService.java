package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Activity-based costing (CO-006): each activity (reference data: pool cost centre, driver unit) collects the net cost of its pool cost centre for the period and charges it to the receiving
 * cost centres / cost objects in proportion to the driver quantity each consumed. The rate per driver unit is the pool divided by the total driver quantity; the last line takes the rounding remainder
 * so the charge equals the pool exactly. Management accounting only (cost-centre actuals), nothing is posted to the ledger.
 */
@Service
public class ActivityCostingService {
    private final RecordStores stores;
    private final CostingService costing;
    private final OrgDirectory org;

    public ActivityCostingService(RecordStores stores, CostingService costing, OrgDirectory org) { this.stores = stores; this.costing = costing; this.org = org; }

    RecordStore store() { return stores.of("co"); }

    public Doc beforeSave(Doc d) {
        String p = Data.str(d.data(), "period");
        List<String> errors = new ArrayList<>();
        if (p == null || !p.matches("\\d{4}-(0[1-9]|1[0-2])")) errors.add("The period must look like 2026-11.");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("Add at least one line: activity, receiving cost centre and driver quantity.");
        int i = 0;
        Map<String, String> poolOf = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) {
            i++;
            String act = Data.str(l, "activity");
            Doc a = store().find("ref." + CoDocTypes.ACTIVITY, act).filter(x -> "ACTIVE".equals(x.status())).orElse(null);
            if (a == null) { errors.add("Line " + i + ": activity " + act + " is not an active activity (Admin Console, Controlling configuration, Activities)."); continue; }
            String pool = Data.str(a.data(), "costCentre");
            if (!org.costCentreExists(pool)) errors.add("Line " + i + ": the pool cost centre " + pool + " of activity " + act + " does not exist.");
            String other = poolOf.putIfAbsent(pool, act);
            if (other != null && !other.equals(act)) errors.add("Line " + i + ": activities " + other + " and " + act + " share the pool cost centre " + pool + "; a run charges one activity per pool.");
            String cc = Data.str(l, "costCentre");
            if (!org.costCentreExists(cc)) errors.add("Line " + i + ": cost centre " + cc + " does not exist.");
            if (cc != null && cc.equals(pool)) errors.add("Line " + i + ": the pool cost centre cannot be charged with its own activity.");
            if (Data.lng(l, "driverQty") <= 0) errors.add("Line " + i + ": the driver quantity must be positive.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc execute(Doc run, String actor) {
        String period = Data.str(run.data(), "period");
        for (Doc other : store().list(RecordStore.Query.of(CoDocTypes.ABCRUN).status("EXECUTED").limit(2000))) {
            if (other.number().equals(run.number()) || !period.equals(Data.str(other.data(), "period")) || !run.companyCode().equals(other.companyCode())) continue;
            for (Map<String, Object> l : Data.lines(run.data()))
                for (Map<String, Object> ol : Data.lines(other.data()))
                    if (Data.str(l, "activity").equals(Data.str(ol, "activity"))) throw new PlatformException.Conflict("Activity " + Data.str(l, "activity") + " was already charged for " + period + " (" + other.number() + "); reverse that run first.");
        }
        LocalDate from = LocalDate.parse(period + "-01"), to = from.withDayOfMonth(from.lengthOfMonth()), date = LocalDate.parse(Data.str(run.data(), "postingDate"));
        String currency = org.companyCurrency(run.companyCode()).orElse("INR");
        Map<String, List<Map<String, Object>>> byActivity = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(run.data())) byActivity.computeIfAbsent(Data.str(l, "activity"), k -> new ArrayList<>()).add(l);
        List<String> created = new ArrayList<>();
        List<Object> rates = new ArrayList<>();
        long charged = 0;
        for (Map.Entry<String, List<Map<String, Object>>> e : byActivity.entrySet()) {
            Doc act = store().find("ref." + CoDocTypes.ACTIVITY, e.getKey()).orElseThrow();
            String pool = Data.str(act.data(), "costCentre");
            long balance = costing.balanceOf(run.companyCode(), pool, from, to);
            if (balance <= 0) throw new PlatformException.Invalid("Pool cost centre " + pool + " of activity " + e.getKey() + " has no cost to charge in " + period + " (balance " + balance + ").");
            long totalQty = e.getValue().stream().mapToLong(l -> Data.lng(l, "driverQty")).sum(), left = balance;
            String rate = BigDecimal.valueOf(balance).divide(BigDecimal.valueOf(totalQty), 4, RoundingMode.HALF_UP).toPlainString();
            for (int i = 0; i < e.getValue().size(); i++) {
                Map<String, Object> l = e.getValue().get(i);
                long share = i == e.getValue().size() - 1 ? left : BigDecimal.valueOf(balance).multiply(BigDecimal.valueOf(Data.lng(l, "driverQty"))).divide(BigDecimal.valueOf(totalQty), 0, RoundingMode.HALF_UP).longValueExact();
                left -= share;
                if (share == 0) continue;
                Map<String, Object> tag = new LinkedHashMap<>();
                tag.put("abcRun", run.number()); tag.put("activity", e.getKey()); tag.put("driverQty", Data.lng(l, "driverQty")); if (Data.str(l, "costObject") != null) tag.put("costObject", Data.str(l, "costObject"));
                created.add(costing.postAllocationActual(Data.str(l, "costCentre"), run.companyCode(), date, "ALLOCATION_IN", share, currency, "co:" + run.number(), "Activity " + e.getKey() + " (" + Data.lng(l, "driverQty") + " " + nz(Data.str(act.data(), "driverUnit")) + " at " + rate + ")", actor, tag).number());
            }
            created.add(costing.postAllocationActual(pool, run.companyCode(), date, "ALLOCATION_OUT", -balance, currency, "co:" + run.number(), "Activity " + e.getKey() + " charged for " + period, actor, Map.of("abcRun", run.number(), "activity", e.getKey())).number());
            rates.add(Data.mapOf("activity", e.getKey(), "pool", pool, "poolCost", balance, "driverQty", totalQty, "ratePerUnit", rate));
            charged += balance;
        }
        Map<String, Object> m = new LinkedHashMap<>(run.data()); m.put("charged", charged); m.put("rates", rates); m.put("actuals", created);
        return run.withData(m).withAmount(charged);
    }

    public Doc reverse(Doc run, String actor) { return costing.reverseRun(run, actor); }

    private static String nz(String s) { return s == null ? "" : s; }

    /** Cost per cost object and activity from executed runs (reversed runs are ignored because their actuals are reversed). */
    public Map<String, Object> costObjects(String company, LocalDate from, LocalDate to) {
        Map<String, long[]> cells = new TreeMap<>(), byObject = new TreeMap<>();
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(20000))) {
            if (a.data().get("abcRun") == null || a.amount() <= 0) continue;
            if ((from != null && a.docDate().isBefore(from)) || (to != null && a.docDate().isAfter(to))) continue;
            String obj = Data.str(a.data(), "costObject") != null ? Data.str(a.data(), "costObject") : Data.str(a.data(), "costCentre");
            cells.computeIfAbsent(obj + "|" + Data.str(a.data(), "activity"), k -> new long[2]);
            long[] c = cells.get(obj + "|" + Data.str(a.data(), "activity")); c[0] += a.amount(); c[1] += Data.lng(a.data(), "driverQty");
            byObject.computeIfAbsent(obj, k -> new long[1])[0] += a.amount();
        }
        List<Object> rows = new ArrayList<>(), totals = new ArrayList<>();
        cells.forEach((k, v) -> { String[] p = k.split("\\|", 2); rows.add(Data.mapOf("costObject", p[0], "activity", p[1], "driverQty", v[1], "amount", v[0])); });
        byObject.forEach((k, v) -> totals.add(Data.mapOf("costObject", k, "amount", v[0])));
        return Data.mapOf("company", company, "rows", rows, "byCostObject", totals, "total", byObject.values().stream().mapToLong(v -> v[0]).sum());
    }
}
