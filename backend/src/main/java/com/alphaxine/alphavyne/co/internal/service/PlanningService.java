package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.internal.config.CoModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Driver-based budgeting and the rolling-forecast workbench (CO-005) and the cost-centre variance dashboard (CO-008). A plan line is a cost centre and cost element with a monthly amount
 * = driver quantity x rate + fixed amount for the months from..to. The forecast of a year uses actuals for the months before the as-of month and the plan (with optional driver scenarios)
 * from the as-of month; the variance view compares actuals with the plan of the months asked for.
 */
@Service
public class PlanningService {
    private final RecordStores stores;
    private final OrgDirectory org;
    private final ConfigApi config;
    private final Clock clock;

    private final CoControlService controls;

    public PlanningService(RecordStores stores, OrgDirectory org, ConfigApi config, Clock clock) { this(stores, org, config, clock, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public PlanningService(RecordStores stores, OrgDirectory org, ConfigApi config, Clock clock, CoControlService controls) { this.stores = stores; this.org = org; this.config = config; this.clock = clock; this.controls = controls; }

    private RecordStore store() { return stores.of("co"); }

    // ---- plan documents -----------------------------------------------------------------------------------------------------------------

    public Doc planBeforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String year = Data.str(d.data(), "year");
        if (year == null || !year.matches("20\\d\\d")) errors.add("The year looks like 2027.");
        if (!org.companyCurrency(d.companyCode()).map(c -> c.equals(d.currency())).orElse(true)) errors.add("Plans are in the company currency.");
        List<Map<String, Object>> lines = new ArrayList<>();
        long total = 0;
        int row = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            row++;
            String cc = Data.str(l, "costCentre");
            if (!org.costCentreExists(cc)) errors.add("Line " + row + ": cost centre " + cc + " does not exist.");
            long from = l.get("fromMonth") == null ? 0 : Data.lng(l, "fromMonth"), to = l.get("toMonth") == null ? 0 : Data.lng(l, "toMonth");
            if (from < 1 || to > 12 || from > to) { errors.add("Line " + row + ": the months must satisfy 1 <= from <= to <= 12."); continue; }
            String driver = Data.str(l, "driver");
            long qty = l.get("driverQty") == null ? 0 : Data.lng(l, "driverQty"), rate = l.get("rate") == null ? 0 : Data.lng(l, "rate"), fixed = l.get("fixed") == null ? 0 : Data.lng(l, "fixed");
            if (driver == null && (qty != 0 || rate != 0)) errors.add("Line " + row + ": a driver quantity and rate need a driver.");
            if (driver != null && qty <= 0) errors.add("Line " + row + ": the driver quantity must be greater than zero.");
            if (driver != null && rate <= 0) errors.add("Line " + row + ": the rate per driver unit must be greater than zero.");
            long credit = l.get("credit") == null ? 0 : Data.lng(l, "credit");   // CO-057: the credit of a planned allocation on the sender, only on a secondary ALLOCATION_ element
            if (credit != 0 && (!String.valueOf(Data.str(l, "costElement")).startsWith("ALLOCATION_") || driver != null || fixed != 0)) errors.add("Line " + row + ": a credit belongs only on an ALLOCATION_ cost element, without driver or fixed amount.");
            if (driver == null && fixed <= 0 && credit <= 0) errors.add("Line " + row + ": give a driver with quantity and rate, or a fixed monthly amount.");
            long monthly = (driver == null ? 0 : qty * rate) + fixed - credit;
            List<Long> months = new ArrayList<>();
            long sum = 0;
            for (int m = 1; m <= 12; m++) { long v = m >= from && m <= to ? monthly : 0; months.add(v); sum += v; }
            Map<String, Object> nl = new LinkedHashMap<>(l);
            nl.put("months", months); nl.put("total", sum);
            lines.add(nl);
            total += sum;
        }
        if (lines.isEmpty() && errors.isEmpty()) errors.add("A plan needs at least one line.");
        if (controls != null) for (Map<String, Object> l : lines) {
            try { controls.guardPlanCostCentre(Data.str(l, "costCentre")); } catch (PlatformException.Invalid x) { errors.add(x.getMessage()); }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("total", total);
        return d.withData(m);
    }

    public Doc planTransition(Doc d, String action) {
        if (!"approve".equals(action)) return d;
        if (controls != null) {
            int year = Integer.parseInt(Data.str(d.data(), "year"));
            for (int month = 1; month <= 12; month++) {
                final int mm = month;
                if (Data.lines(d.data()).stream().anyMatch(l -> l.get("months") instanceof List<?> ms && Data.lng(Map.of("v", ms.get(mm - 1)), "v") != 0)) controls.guardPeriod(d.companyCode(), LocalDate.of(year, month, 1), "PLAN");
            }
        }
        boolean multi = config.bool(com.alphaxine.alphavyne.co.api.CoA1.CFG_PLAN_MULTI, "*");
        String label = Data.str(d.data(), "version");
        if (multi) {
            if (label == null || label.isBlank()) throw new PlatformException.Invalid("Name the version label of the plan (co.plan.multi_version is on).");
            for (Doc o : store().list(RecordStore.Query.of(CoDocTypes.PLAN).company(d.companyCode()).status("APPROVED").limit(1000)))
                if (!o.number().equals(d.number()) && Data.str(o.data(), "year").equals(Data.str(d.data(), "year")) && Data.str(o.data(), "planKind").equals(Data.str(d.data(), "planKind")) && label.equalsIgnoreCase(Data.str(o.data(), "version")))
                    throw new PlatformException.Conflict("Version " + label + " of this year and kind is already approved (" + o.number() + ").");
            return d;
        }
        for (Doc o : store().list(RecordStore.Query.of(CoDocTypes.PLAN).company(d.companyCode()).status("APPROVED").limit(1000)))
            if (!o.number().equals(d.number()) && Data.str(o.data(), "year").equals(Data.str(d.data(), "year")) && Data.str(o.data(), "planKind").equals(Data.str(d.data(), "planKind"))) store().update(o.withStatus("SUPERSEDED"));
        return d;
    }

    private Doc plan(String number, String company) {
        Doc p = store().find(CoDocTypes.PLAN, number).orElseThrow(() -> new PlatformException.NotFound("Plan " + number + " not found."));
        if (!p.companyCode().equals(company)) throw new PlatformException.Invalid("Plan " + number + " belongs to company " + p.companyCode() + ".");
        return p;
    }

    // ---- actuals by month ---------------------------------------------------------------------------------------------------------------

    /** cost centre | element | month(1-12) -> amount, for postings of the year (settlements and allocations included: they are part of what the cost centre bears). */
    public Map<String, long[]> actualsOfYear(String company, int year) {
        Map<String, long[]> out = new TreeMap<>();
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(200_000))) {
            LocalDate d = a.docDate();
            if (d == null || d.getYear() != year) continue;
            out.computeIfAbsent(Data.str(a.data(), "costCentre") + "\u0000" + Data.str(a.data(), "costElement"), k -> new long[13])[d.getMonthValue()] += a.amount();
        }
        return out;
    }

    private static int[] ym(String s, int defYear, int defMonth) {
        if (s == null || s.isBlank()) return new int[] {defYear, defMonth};
        if (!s.matches("\\d{4}-(0[1-9]|1[0-2])")) throw new PlatformException.Invalid("Months look like 2027-03.");
        return new int[] {Integer.parseInt(s.substring(0, 4)), Integer.parseInt(s.substring(5))};
    }

    // ---- rolling forecast ---------------------------------------------------------------------------------------------------------------

    /** @param scenario driver changes such as "HEADCOUNT:+500,MACHINE_HRS:-1000" (basis points of the driver quantity), applied to plan months from the as-of month. */
    public Map<String, Object> forecast(String company, String planNumber, String asOf, String scenario) {
        Doc p = plan(planNumber, company);
        int year = Integer.parseInt(Data.str(p.data(), "year"));
        YearMonth now = YearMonth.now(clock);
        int[] a = ym(asOf, year, year == now.getYear() ? now.getMonthValue() : 1);
        int asOfMonth = a[0] < year ? 1 : a[0] > year ? 13 : a[1];
        Map<String, Long> bp = new LinkedHashMap<>();
        if (scenario != null && !scenario.isBlank()) for (String part : scenario.split(",")) {
            String[] kv = part.trim().split(":");
            if (kv.length != 2 || !kv[1].trim().matches("[+-]?\\d{1,6}")) throw new PlatformException.Invalid("A scenario entry looks like HEADCOUNT:+500 (basis points of the driver quantity).");
            if (store().find("ref." + CoDocTypes.DRIVER, kv[0].trim()).isEmpty()) throw new PlatformException.Invalid("Driver " + kv[0].trim() + " is not configured.");
            bp.put(kv[0].trim(), Long.parseLong(kv[1].trim().replace("+", "")));
        }
        Map<String, long[]> actual = actualsOfYear(company, year);
        Map<String, long[]> planM = new TreeMap<>(), fcM = new TreeMap<>();
        for (Map<String, Object> l : Data.lines(p.data())) {
            String key = Data.str(l, "costCentre") + "\u0000" + Data.str(l, "costElement");
            long[] pl = planM.computeIfAbsent(key, k -> new long[13]), fc = fcM.computeIfAbsent(key, k -> new long[13]);
            String driver = Data.str(l, "driver");
            long qty = l.get("driverQty") == null ? 0 : Data.lng(l, "driverQty"), rate = l.get("rate") == null ? 0 : Data.lng(l, "rate"), fixed = l.get("fixed") == null ? 0 : Data.lng(l, "fixed");
            List<?> months = (List<?>) l.get("months");
            for (int m = 1; m <= 12; m++) {
                long base = ((Number) months.get(m - 1)).longValue();
                pl[m] += base;
                long v = base;
                if (base != 0 && driver != null && bp.containsKey(driver) && m >= asOfMonth) v = Math.round(qty * (10000 + bp.get(driver)) / 10000.0) * rate + fixed;
                fc[m] += v;
            }
        }
        java.util.Set<String> keys = new java.util.TreeSet<>(planM.keySet()); keys.addAll(actual.keySet());
        Map<String, long[]> perCc = new TreeMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        long budgetTotal = 0, estimateTotal = 0;
        for (String k : keys) {
            String[] kp = k.split("\u0000", 2);
            long[] pl = planM.getOrDefault(k, new long[13]), fc = fcM.getOrDefault(k, new long[13]), ac = actual.getOrDefault(k, new long[13]);
            List<Long> months = new ArrayList<>(), plan12 = new ArrayList<>();
            long est = 0, bud = 0;
            for (int m = 1; m <= 12; m++) { long v = m < asOfMonth ? ac[m] : fc[m]; months.add(v); plan12.add(pl[m]); est += v; bud += pl[m]; }
            rows.add(Data.mapOf("costCentre", kp[0], "costElement", kp[1], "months", months, "plan", plan12, "estimate", est, "budget", bud, "difference", est - bud));
            long[] cc = perCc.computeIfAbsent(kp[0], x -> new long[2]); cc[0] += bud; cc[1] += est;
            budgetTotal += bud; estimateTotal += est;
        }
        List<Map<String, Object>> ccRows = new ArrayList<>();
        perCc.forEach((c, v) -> ccRows.add(Data.mapOf("costCentre", c, "budget", v[0], "estimate", v[1], "difference", v[1] - v[0])));
        List<Object> actualMonths = new ArrayList<>();
        for (int m = 1; m <= 12; m++) actualMonths.add(m < asOfMonth ? "ACTUAL" : "FORECAST");
        return Data.mapOf("plan", p.number(), "year", year, "currency", p.currency(), "asOfMonth", Math.min(asOfMonth, 13), "monthBasis", actualMonths, "scenario", bp, "rows", rows, "byCostCentre", ccRows,
                "budget", budgetTotal, "estimate", estimateTotal, "difference", estimateTotal - budgetTotal,
                "assumption", "Months before the as-of month are posted actuals; from the as-of month the plan applies, with the driver quantity of lines using a scenario driver changed by the given basis points (rate and fixed amount unchanged). Cost centres and elements with actuals but no plan line appear with a zero plan. Each result is a what-if: nothing is stored.");
    }

    // ---- variance dashboard ---------------------------------------------------------------------------------------------------------------

    public Map<String, Object> variance(String company, String planNumber, String from, String to, String costCentre) {
        Doc p = plan(planNumber, company);
        int year = Integer.parseInt(Data.str(p.data(), "year"));
        int[] f = ym(from, year, 1), t = ym(to, year, 12);
        if (f[0] != year || t[0] != year || f[1] > t[1]) throw new PlatformException.Invalid("Choose months of " + year + ", from not after to.");
        long amber = config.number(CoModuleConfig.Keys.VARIANCE_AMBER_BP, null), red = config.number(CoModuleConfig.Keys.VARIANCE_RED_BP, null);
        Map<String, long[]> bud = new TreeMap<>(), act = new TreeMap<>();
        for (Map<String, Object> l : Data.lines(p.data())) {
            long[] b = bud.computeIfAbsent(Data.str(l, "costCentre") + "\u0000" + Data.str(l, "costElement"), k -> new long[1]);
            List<?> months = (List<?>) l.get("months");
            for (int m = f[1]; m <= t[1]; m++) b[0] += ((Number) months.get(m - 1)).longValue();
        }
        for (Map.Entry<String, long[]> e : actualsOfYear(company, year).entrySet()) {
            long[] a = act.computeIfAbsent(e.getKey(), k -> new long[1]);
            for (int m = f[1]; m <= t[1]; m++) a[0] += e.getValue()[m];
        }
        java.util.Set<String> keys = new java.util.TreeSet<>(bud.keySet()); keys.addAll(act.keySet());
        Map<String, long[]> perCc = new TreeMap<>();
        List<Map<String, Object>> elements = new ArrayList<>();
        for (String k : keys) {
            String[] kp = k.split("\u0000", 2);
            long b = bud.getOrDefault(k, new long[1])[0], a = act.getOrDefault(k, new long[1])[0];
            long[] cc = perCc.computeIfAbsent(kp[0], x -> new long[2]); cc[0] += b; cc[1] += a;
            if (costCentre != null && costCentre.equals(kp[0])) elements.add(Data.mapOf("costElement", kp[1], "budget", b, "actual", a, "variance", a - b, "variancePct", b > 0 ? Math.round((a - b) * 10000.0 / b) : null));
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long tb = 0, ta = 0;
        for (var e : perCc.entrySet()) {
            long b = e.getValue()[0], a = e.getValue()[1], v = a - b;
            Long vp = b > 0 ? Math.round(v * 10000.0 / b) : null;
            String status = b == 0 ? (a > 0 ? "NO_BUDGET" : "OK") : vp > red ? "RED" : vp > amber ? "AMBER" : "OK";
            rows.add(Data.mapOf("costCentre", e.getKey(), "budget", b, "actual", a, "variance", v, "variancePct", vp, "status", status));
            tb += b; ta += a;
        }
        // profit-centre view: the same budget and actuals summed by the profit centre of each cost centre assignment (cost centres without one are shown as "(none)")
        Map<String, long[]> perPc = new TreeMap<>();
        for (var e : perCc.entrySet()) {
            String pc = store().find("ref." + CoDocTypes.CC_ASSIGNMENT, e.getKey()).map(a -> Data.str(a.data(), "profitCentre")).orElse(null);
            long[] v = perPc.computeIfAbsent(pc == null ? "(none)" : pc, x -> new long[2]); v[0] += e.getValue()[0]; v[1] += e.getValue()[1];
        }
        List<Map<String, Object>> pcRows = new ArrayList<>();
        for (var e : perPc.entrySet()) {
            long b = e.getValue()[0], a = e.getValue()[1], v = a - b;
            Long vp = b > 0 ? Math.round(v * 10000.0 / b) : null;
            pcRows.add(Data.mapOf("profitCentre", e.getKey(), "budget", b, "actual", a, "variance", v, "variancePct", vp, "status", b == 0 ? (a > 0 ? "NO_BUDGET" : "OK") : vp > red ? "RED" : vp > amber ? "AMBER" : "OK"));
        }
        // trend over the whole plan year: budget and actual per month (optionally one cost centre), cumulative as well
        long[] bm = new long[13], am = new long[13];
        for (Map<String, Object> l : Data.lines(p.data())) {
            if (costCentre != null && !costCentre.isBlank() && !costCentre.equals(Data.str(l, "costCentre"))) continue;
            List<?> months = (List<?>) l.get("months");
            for (int m = 1; m <= 12; m++) bm[m] += ((Number) months.get(m - 1)).longValue();
        }
        for (Map.Entry<String, long[]> e : actualsOfYear(company, year).entrySet()) {
            if (costCentre != null && !costCentre.isBlank() && !costCentre.equals(e.getKey().split("\u0000", 2)[0])) continue;
            for (int m = 1; m <= 12; m++) am[m] += e.getValue()[m];
        }
        List<Map<String, Object>> trend = new ArrayList<>();
        long cb = 0, ca = 0;
        for (int m = 1; m <= 12; m++) { cb += bm[m]; ca += am[m]; trend.add(Data.mapOf("month", m, "budget", bm[m], "actual", am[m], "cumulativeBudget", cb, "cumulativeActual", ca)); }
        return Data.mapOf("plan", p.number(), "year", year, "fromMonth", f[1], "toMonth", t[1], "currency", p.currency(), "rows", rows, "profitCentres", pcRows, "trend", trend, "elements", elements, "costCentre", costCentre,
                "budget", tb, "actual", ta, "variance", ta - tb, "amberBp", amber, "redBp", red,
                "assumption", "Variance = actual - budget (positive is an overspend). Budget is the plan's monthly amounts of the months chosen; actual is posted cost-centre actuals of the same months, including allocations and settlements. AMBER and RED when the overspend exceeds the configured share of the budget.");
    }

    // ---- saving a forecast, top-down planning, CSV --------------------------------------------------------------------------------------

    /**
     * The header and lines of a FORECAST plan version that freezes what the workbench shows: one fixed-amount line per cost centre, cost element and month (actuals before the as-of month,
     * forecast after), zero months left out. The caller creates it as a draft document, which then goes through the normal approval, so a saved forecast supersedes the earlier approved forecast of the year.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> forecastAsPlan(String company, String planNumber, String asOf, String scenario, String name) {
        Map<String, Object> f = forecast(company, planNumber, asOf, scenario);
        List<Map<String, Object>> lines = new ArrayList<>();
        long omitted = 0;
        for (Map<String, Object> r : (List<Map<String, Object>>) f.get("rows")) {
            List<Long> months = (List<Long>) r.get("months");
            for (int m = 1; m <= 12; m++) {
                long v = months.get(m - 1);
                if (v < 0) { omitted += -v; continue; }   // a plan line is a cost; net credits (allocations out, activity absorbed) are reported, not saved
                if (v == 0) continue;
                lines.add(Data.mapOf("costCentre", Data.str(r, "costCentre"), "costElement", Data.str(r, "costElement"), "fixed", v, "fromMonth", (long) m, "toMonth", (long) m));
            }
        }
        if (lines.isEmpty()) throw new PlatformException.Invalid("The forecast has no amounts to save.");
        String label = name == null || name.isBlank() ? "Forecast as of month " + f.get("asOfMonth") + " from " + planNumber : name;
        Map<String, Object> header = Data.mapOf("name", label, "companyCode", company, "year", String.valueOf(f.get("year")), "planKind", "FORECAST", "currency", Data.str(f, "currency"), "basedOn", planNumber, "asOfMonth", ((Number) f.get("asOfMonth")).longValue(), "omittedCredits", omitted);
        return Data.mapOf("header", header, "lines", lines);
    }

    /**
     * Top-down planning: a total for one cost element and year is spread over cost centres by prior-year actual of that element (basis PRIOR_YEAR), equally (EQUAL) or by the given weights (WEIGHTS), then over
     * the months from..to evenly; rounding remainders go to the last cost centre and the last month so the lines add up to the total exactly. Returns plan lines for review; nothing is saved.
     */
    public Map<String, Object> topDown(String company, int year, String costElement, long total, String basis, Map<String, Long> weights, List<String> costCentres, int fromMonth, int toMonth) {
        List<String> errors = new ArrayList<>();
        if (total <= 0) errors.add("The total must be greater than zero.");
        if (fromMonth < 1 || toMonth > 12 || fromMonth > toMonth) errors.add("The months must satisfy 1 <= from <= to <= 12.");
        if (costCentres == null || costCentres.isEmpty()) errors.add("Name the cost centres to plan.");
        else for (String c : costCentres) if (!org.costCentreExists(c)) errors.add("Cost centre " + c + " does not exist.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Long> w = new LinkedHashMap<>();
        String used = basis == null ? "EQUAL" : basis;
        switch (used) {
            case "PRIOR_YEAR" -> {
                Map<String, long[]> prior = actualsOfYear(company, year - 1);
                for (String c : costCentres) { long v = 0; long[] a = prior.get(c + "\u0000" + costElement); if (a != null) for (int m = 1; m <= 12; m++) v += a[m]; w.put(c, Math.max(v, 0)); }
                if (w.values().stream().mapToLong(Long::longValue).sum() == 0) { used = "EQUAL"; w.clear(); }
            }
            case "WEIGHTS" -> { for (String c : costCentres) w.put(c, weights == null ? 0L : weights.getOrDefault(c, 0L)); if (w.values().stream().mapToLong(Long::longValue).sum() <= 0) throw new PlatformException.Invalid("Give a positive weight for at least one cost centre."); }
            case "EQUAL" -> {}
            default -> throw new PlatformException.Invalid("The basis is PRIOR_YEAR, EQUAL or WEIGHTS.");
        }
        if (w.isEmpty()) for (String c : costCentres) w.put(c, 1L);
        long sum = w.values().stream().mapToLong(Long::longValue).sum(), left = total;
        int n = toMonth - fromMonth + 1;
        List<Map<String, Object>> lines = new ArrayList<>();
        List<String> order = new ArrayList<>(w.keySet());
        for (int i = 0; i < order.size(); i++) {
            String c = order.get(i);
            long share = i == order.size() - 1 ? left : java.math.BigDecimal.valueOf(total).multiply(java.math.BigDecimal.valueOf(w.get(c))).divide(java.math.BigDecimal.valueOf(sum), 0, java.math.RoundingMode.HALF_UP).longValueExact();
            left -= share;
            if (share <= 0) continue;
            long perMonth = share / n, rest = share - perMonth * n;
            if (perMonth > 0) lines.add(Data.mapOf("costCentre", c, "costElement", costElement, "fixed", perMonth, "fromMonth", (long) fromMonth, "toMonth", (long) (rest > 0 ? toMonth - 1 : toMonth)));
            if (rest > 0) lines.add(Data.mapOf("costCentre", c, "costElement", costElement, "fixed", perMonth + rest, "fromMonth", (long) toMonth, "toMonth", (long) toMonth));
        }
        return Data.mapOf("basis", used, "year", year, "total", total, "lines", lines);
    }

    static final String CSV_HEAD = "costCentre,costElement,driver,driverQty,rate,fixed,fromMonth,toMonth";

    /** The plan's lines as CSV (the columns of the line grid), for editing in a spreadsheet. */
    public String exportCsv(Doc plan) {
        StringBuilder b = new StringBuilder(CSV_HEAD).append('\n');
        for (Map<String, Object> l : Data.lines(plan.data())) {
            String[] cols = {"costCentre", "costElement", "driver", "driverQty", "rate", "fixed", "fromMonth", "toMonth"};
            for (int i = 0; i < cols.length; i++) { Object v = l.get(cols[i]); b.append(i == 0 ? "" : ",").append(csv(v == null ? "" : String.valueOf(v))); }
            b.append('\n');
        }
        return b.toString();
    }

    private static String csv(String v) { return v.contains(",") || v.contains("\"") || v.contains("\n") ? "\"" + v.replace("\"", "\"\"") + "\"" : v; }

    /** Parses CSV in the export layout into plan lines; every problem is reported with its line number and nothing is created when there is one. */
    public List<Map<String, Object>> parseCsv(String text) {
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        String[] rows = text == null ? new String[0] : text.replace("\r", "").split("\n");
        if (rows.length == 0 || !rows[0].trim().equalsIgnoreCase(CSV_HEAD)) throw new PlatformException.Invalid("The first line must be the header: " + CSV_HEAD);
        for (int i = 1; i < rows.length; i++) {
            if (rows[i].isBlank()) continue;
            List<String> c = splitCsv(rows[i]);
            if (c.size() != 8) { errors.add("Line " + (i + 1) + ": expected 8 columns, found " + c.size() + "."); continue; }
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("costCentre", c.get(0).trim()); l.put("costElement", c.get(1).trim());
            if (!c.get(2).isBlank()) l.put("driver", c.get(2).trim());
            String[] nums = {"driverQty", "rate", "fixed", "fromMonth", "toMonth"};
            for (int k = 0; k < nums.length; k++) {
                String v = c.get(3 + k).trim();
                if (v.isEmpty()) continue;
                if (!v.matches("-?\\d{1,15}")) { errors.add("Line " + (i + 1) + ": " + nums[k] + " must be a whole number (minor units for amounts)."); continue; }
                l.put(nums[k], Long.parseLong(v));
            }
            lines.add(l);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (lines.isEmpty()) throw new PlatformException.Invalid("The file has no data lines.");
        return lines;
    }

    private static List<String> splitCsv(String row) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < row.length(); i++) {
            char ch = row.charAt(i);
            if (q) { if (ch == '"' && i + 1 < row.length() && row.charAt(i + 1) == '"') { cur.append('"'); i++; } else if (ch == '"') q = false; else cur.append(ch); }
            else if (ch == '"') q = true; else if (ch == ',') { out.add(cur.toString()); cur.setLength(0); } else cur.append(ch);
        }
        out.add(cur.toString());
        return out;
    }
}
