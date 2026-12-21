package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW1;
import com.alphaxine.alphavyne.ps.api.PsW2;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Gap wave 2 Project System reads (all read only): PS-049 assignments priced at the grade rates and the over-allocated employees, PS-061 the customer contract against its billing plan, PS-050 the controlled
 * documents of a project by WBS element, PS-006 the planned cost of a network by activity type, PS-024 interest on the cost a project has funded before it was billed.
 */
@Service
public class PsW2Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final CostRateApi costRates;
    private final RateCardService rateCards;
    private final ProjectBillingApi billing;

    public PsW2Service(RecordStores stores, ConfigApi config, CostRateApi costRates, RateCardService rateCards, ProjectBillingApi billing) { this.stores = stores; this.config = config; this.costRates = costRates; this.rateCards = rateCards; this.billing = billing; }

    private RecordStore ps() { return stores.of("ps"); }

    private Doc project(String number) { return ps().find(PsDocTypes.PROJECT, number).orElseThrow(() -> new PlatformException.NotFound("Project " + number + " does not exist.")); }

    static BigDecimal hours(long milliPerDay, long days) { return BigDecimal.valueOf(milliPerDay).multiply(BigDecimal.valueOf(days)).movePointLeft(3); }

    static String plain(BigDecimal b) { return b.signum() == 0 ? "0" : b.stripTrailingZeros().toPlainString(); }

    // ---- PS-049

    /** Assignments of a project over a window: working days (Monday to Friday), hours, cost at the cost rate of the grade on the first day, billing at the rate card. An unrated line is listed, never priced at zero. */
    public Map<String, Object> assignments(String projectNo, LocalDate from, LocalDate to) {
        Doc prj = project(projectNo);
        List<Map<String, Object>> rows = new ArrayList<>();
        long cost = 0, bill = 0, unrated = 0;
        BigDecimal totalHours = BigDecimal.ZERO;
        for (Doc a : ps().list(RecordStore.Query.of("ref." + PsW2.ASSIGNMENT).status("ACTIVE").data("project", projectNo).limit(20000))) {
            LocalDate af = PsW2Validators.date(a.data(), "fromDate"), at = PsW2Validators.date(a.data(), "toDate");
            LocalDate f = from != null && from.isAfter(af) ? from : af, t = to != null && to.isBefore(at) ? to : at;
            if (t.isBefore(f)) continue;
            long days = PsW2Validators.workingDays(f, t), perDay = Data.lng(a.data(), "hoursMilliPerDay");
            BigDecimal h = hours(perDay, days);
            String grade = Data.str(a.data(), "grade"), emp = Data.str(a.data(), "employee");
            var cr = costRates.rate(prj.companyCode(), grade, f);
            var bc = rateCards.resolve(emp, grade, Data.str(prj.data(), "customer"), projectNo, prj.currency(), f);
            Long costPerHour = cr.filter(r -> prj.currency() == null || prj.currency().equals(r.currency())).map(CostRateApi.Rate::costPerHourMinor).orElse(null);
            Long billPerHour = bc.status() == RateCardService.Status.OK ? bc.ratePerHour() : null;
            boolean billable = "YES".equals(Data.str(a.data(), "billable"));
            Long c = costPerHour == null ? null : h.multiply(BigDecimal.valueOf(costPerHour)).setScale(0, RoundingMode.HALF_UP).longValueExact();
            Long b = !billable || billPerHour == null ? null : h.multiply(BigDecimal.valueOf(billPerHour)).setScale(0, RoundingMode.HALF_UP).longValueExact();
            boolean noRate = costPerHour == null || (billable && billPerHour == null);
            if (noRate) unrated++;
            if (c != null) cost += c;
            if (b != null) bill += b;
            totalHours = totalHours.add(h);
            rows.add(Data.mapOf("assignment", a.number(), "employee", emp, "wbs", Data.str(a.data(), "wbs"), "grade", grade, "from", f.toString(), "to", t.toString(), "workingDays", days, "hours", plain(h), "billable", billable,
                    "costPerHour", costPerHour, "billPerHour", billPerHour, "cost", c, "billing", b, "rateStatus", noRate ? (costPerHour == null ? "NO_COST_RATE" : bc.status().name()) : "OK"));
        }
        return Data.mapOf("project", projectNo, "currency", prj.currency(), "rows", rows, "hours", plain(totalHours), "plannedCost", cost, "plannedBilling", bill, "plannedMargin", bill - cost, "unrated", unrated,
                "note", "Hours are Monday to Friday between the dates (no holiday calendar). A line whose grade has no cost rate or no billing rate in the project currency is listed as unrated and left out of the totals.");
    }

    /** Employees whose assignments over all projects add up to more than ps.assignment.day_hours_milli on a working day in the window, with the first and last such day and the largest total. */
    public Map<String, Object> overAllocated(LocalDate from, LocalDate to) {
        long cap = config.number(PsW2.CFG_DAY_HOURS_MILLI, null);
        if (cap <= 0) throw new PlatformException.Invalid(PsW2.CFG_DAY_HOURS_MILLI + " is not set; set the hours per working day first.");
        if (from == null || to == null || to.isBefore(from) || from.plusDays(800).isBefore(to)) throw new PlatformException.Invalid("Give a window of at most 800 days.");
        Map<String, List<Doc>> byEmp = new LinkedHashMap<>();
        for (Doc a : ps().list(RecordStore.Query.of("ref." + PsW2.ASSIGNMENT).status("ACTIVE").limit(50000))) byEmp.computeIfAbsent(Data.str(a.data(), "employee"), k -> new ArrayList<>()).add(a);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var e : byEmp.entrySet()) {
            LocalDate first = null, last = null; long max = 0; long daysOver = 0;
            for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
                if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
                long sum = 0;
                for (Doc a : e.getValue()) { LocalDate af = PsW2Validators.date(a.data(), "fromDate"), at = PsW2Validators.date(a.data(), "toDate"); if (!day.isBefore(af) && !day.isAfter(at)) sum += Data.lng(a.data(), "hoursMilliPerDay"); }
                if (sum > cap) { if (first == null) first = day; last = day; daysOver++; max = Math.max(max, sum); }
            }
            if (first != null) rows.add(Data.mapOf("employee", e.getKey(), "firstDay", first.toString(), "lastDay", last.toString(), "daysOver", daysOver, "maxHours", plain(BigDecimal.valueOf(max).movePointLeft(3)), "limitHours", plain(BigDecimal.valueOf(cap).movePointLeft(3))));
        }
        return Data.mapOf("from", from.toString(), "to", to.toString(), "rows", rows, "count", (long) rows.size());
    }

    // ---- PS-061

    /** The contract of a project against its billing plan: value, plan value, difference, billed so far and what is left; with the SLA it names. */
    public Map<String, Object> contractLink(String projectNo) {
        Doc prj = project(projectNo);
        long billed = 0;
        for (ProjectBillingApi.Posted p : billing.posted(projectNo)) billed += p.net();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc c : ps().list(RecordStore.Query.of(PsW1.CONTRACT).data("project", projectNo).limit(1000))) {
            String plan = Data.str(c.data(), "billingPlan"), sla = Data.str(c.data(), "sla");
            Doc bp = plan == null ? null : ps().find(PsDocTypes.BILLPLAN, plan).orElse(null);
            long cv = Data.lng(c.data(), "contractValue"), pv = bp == null ? 0 : Data.lng(bp.data(), "contractValue");
            Map<String, Object> slaRow = null;
            if (sla != null) { Doc s = ps().find("ref." + PsW2.SLA, sla).orElse(null); if (s != null) slaRow = Data.mapOf("code", sla, "name", Data.str(s.data(), "name"), "responseMinutes", Data.lng(s.data(), "responseMinutes"), "resolutionMinutes", Data.lng(s.data(), "resolutionMinutes"), "availabilityBp", Data.lng(s.data(), "availabilityBp"), "creditBp", Data.lng(s.data(), "creditBp")); }
            rows.add(Data.mapOf("contract", c.number(), "status", c.status(), "validFrom", Data.str(c.data(), "validFrom"), "validTo", Data.str(c.data(), "validTo"), "contractValue", cv, "billingPlan", plan, "billingPlanStatus", bp == null ? null : bp.status(), "planValue", bp == null ? null : pv,
                    "difference", bp == null ? null : cv - pv, "matches", bp != null && cv == pv, "sla", slaRow));
        }
        return Data.mapOf("project", projectNo, "currency", prj.currency(), "contracts", rows, "billed", billed, "note", "Billed is the net of the posted, not cancelled project invoices. A contract without a billing plan, or whose value differs from the plan, is flagged.");
    }

    // ---- PS-050

    /** The documents of a project by WBS element; an element that has none, and the elements whose only documents are obsolete, are listed so a missing deliverable is visible. */
    public Map<String, Object> wbsDocuments(String projectNo) {
        Doc prj = project(projectNo);
        Map<String, List<Map<String, Object>>> byWbs = new TreeMap<>();
        for (Doc d : ps().list(RecordStore.Query.of("ref." + PsW2.WBS_DOCUMENT).status("ACTIVE").data("project", projectNo).limit(20000)))
            byWbs.computeIfAbsent(Data.str(d.data(), "wbs") == null ? "(project)" : Data.str(d.data(), "wbs"), k -> new ArrayList<>()).add(Data.mapOf("code", d.number(), "kind", Data.str(d.data(), "docKind"), "title", Data.str(d.data(), "title"), "reference", Data.str(d.data(), "reference"), "version", Data.str(d.data(), "version"), "status", Data.str(d.data(), "docStatus")));
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> without = new ArrayList<>();
        for (String w : PsW2Validators.wbsOf(prj)) if (!byWbs.containsKey(w)) without.add(w);
        for (var e : byWbs.entrySet()) {
            long released = e.getValue().stream().filter(x -> "RELEASED".equals(x.get("status"))).count();
            rows.add(Data.mapOf("wbs", e.getKey(), "documents", e.getValue(), "released", released, "onlyObsoleteOrDraft", released == 0));
        }
        return Data.mapOf("project", projectNo, "rows", rows, "wbsWithoutDocuments", without);
    }

    // ---- PS-048

    /**
     * Sales orders linked to projects (PS_ORDER_LINK): per link the order's status, customer and value (priced lines; lines priced from conditions count apart), grouped by project, and the open orders of
     * customers that have a project in the company but no link. Read only; the order is never changed from here.
     */
    public Map<String, Object> orderBacklog(String company, java.util.function.Predicate<Doc> visible) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Long> byProject = new TreeMap<>();
        java.util.Set<String> linked = new java.util.HashSet<>();
        for (Doc l : ps().list(RecordStore.Query.of("ref." + PsW2.ORDER_LINK).status("ACTIVE").limit(20000))) {
            Doc prj = ps().find(PsDocTypes.PROJECT, Data.str(l.data(), "project")).orElse(null);
            if (prj == null || !company.equals(prj.companyCode()) || !visible.test(prj)) continue;
            Doc so = stores.of("sd").find("ORDER", Data.str(l.data(), "salesOrder")).orElse(null);
            if (so == null) continue;
            long value = 0; int unpriced = 0;
            for (Map<String, Object> ln : Data.lines(so.data())) {
                if (ln.get("unitPrice") == null) { unpriced++; continue; }
                value += BigDecimal.valueOf(com.alphaxine.alphavyne.platform.common.records.Qty.milli(ln, "qty")).multiply(BigDecimal.valueOf(Data.lng(ln, "unitPrice"))).divide(BigDecimal.valueOf(1000), 0, RoundingMode.HALF_UP).longValueExact();
            }
            linked.add(so.number());
            byProject.merge(prj.number(), value, Long::sum);
            rows.add(Data.mapOf("link", l.number(), "project", prj.number(), "wbs", Data.str(l.data(), "wbs"), "salesOrder", so.number(), "orderStatus", so.status(), "customer", so.partnerId(), "orderValue", value, "unpricedLines", (long) unpriced));
        }
        java.util.Set<String> customers = new java.util.HashSet<>();
        for (Doc p : ps().list(RecordStore.Query.of(PsDocTypes.PROJECT).company(company).limit(50000))) if (visible.test(p) && Data.str(p.data(), "customer") != null) customers.add(Data.str(p.data(), "customer"));
        List<Map<String, Object>> unlinked = new ArrayList<>();
        for (Doc so : stores.of("sd").list(RecordStore.Query.of("ORDER").company(company).limit(100000)))
            if (!linked.contains(so.number()) && customers.contains(so.partnerId()) && java.util.List.of("OPEN", "PARTIALLY_DELIVERED").contains(so.status()))
                unlinked.add(Data.mapOf("salesOrder", so.number(), "customer", so.partnerId(), "status", so.status()));
        return Data.mapOf("companyCode", company, "rows", rows, "valueByProject", byProject, "openOrdersWithoutProject", unlinked,
                "note", "The order value adds the lines that carry a price; lines priced from conditions are counted in unpricedLines. Orders in different currencies are not converted.");
    }

    // ---- PS-026

    /**
     * Employee expense claims (booked or paid) whose lines name this project and are marked re-billable: per WBS element and category, with the claim and employee. Read only: the flag is data for the
     * billing person; nothing is billed or posted from here (the client's contract decides what may be re-billed, and tax on a re-billed expense follows the invoice from Sales).
     */
    public Map<String, Object> rebillableExpenses(String projectNo) {
        project(projectNo);
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Long> byWbs = new TreeMap<>(), byCategory = new TreeMap<>();
        long total = 0, notRebillable = 0;
        for (Doc c : stores.of("fi").list(RecordStore.Query.of(com.alphaxine.alphavyne.fi.api.FiA2Pay.EXPENSE_CLAIM).limit(200000))) {
            if (!"POSTED".equals(c.status()) && !"PAID".equals(c.status())) continue;
            for (Map<String, Object> l : Data.lines(c.data())) {
                if (!projectNo.equals(Data.str(l, "project"))) continue;
                long a = Data.lng(l, "amount");
                if (!Boolean.TRUE.equals(l.get("rebillable"))) { notRebillable += a; continue; }
                String w = Data.str(l, "wbs") == null ? "(project)" : Data.str(l, "wbs");
                byWbs.merge(w, a, Long::sum); byCategory.merge(String.valueOf(Data.str(l, "category")), a, Long::sum);
                total += a;
                rows.add(Data.mapOf("claim", c.number(), "employee", Data.str(c.data(), "employee"), "expenseDate", Data.str(l, "expenseDate"), "category", Data.str(l, "category"), "wbs", w, "amount", a, "receiptRef", Data.str(l, "receiptRef")));
            }
        }
        return Data.mapOf("project", projectNo, "rows", rows, "rebillableTotal", total, "byWbs", byWbs, "byCategory", byCategory, "projectExpensesNotMarkedRebillable", notRebillable,
                "note", "Only claims that are booked or paid count. Amounts are as claimed (no tax). Nothing is billed from this report.");
    }

    // ---- PS-047

    /**
     * What the project needs in materials: the requirement records and the components of the activities of its networks, by material and month of the need date (an activity component is needed on the
     * network start; the schedule is not recomputed here). A requirement list only: no requisition, planned order or reservation is created.
     */
    public Map<String, Object> materialRequirements(String projectNo) {
        project(projectNo);
        Map<String, Long> byKey = new TreeMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc r : ps().list(RecordStore.Query.of("ref." + PsW2.MATERIAL_REQ).status("ACTIVE").data("project", projectNo).limit(50000))) {
            long q = Data.lng(r.data(), "qtyMilli");
            String month = Data.str(r.data(), "requiredDate").substring(0, 7);
            byKey.merge(Data.str(r.data(), "material") + "|" + month + "|" + Data.str(r.data(), "uom"), q, Long::sum);
            rows.add(Data.mapOf("source", "REQUIREMENT", "code", r.number(), "wbs", Data.str(r.data(), "wbs"), "material", Data.str(r.data(), "material"), "qtyMilli", q, "uom", Data.str(r.data(), "uom"), "needed", Data.str(r.data(), "requiredDate"), "status", Data.str(r.data(), "reqStatus")));
        }
        for (Doc n : ps().list(RecordStore.Query.of(PsDocTypes.NETWORK).data("project", projectNo).limit(5000))) {
            if ("CLOSED".equals(n.status())) continue;
            String start = n.docDate() != null ? n.docDate().toString() : project(projectNo).docDate() == null ? null : project(projectNo).docDate().toString();
            for (Map<String, Object> l : Data.lines(n.data())) {
                String m = Data.str(l, "componentMaterial");
                if (m == null || Data.lng(l, "componentQtyMilli") <= 0) continue;
                long q = Data.lng(l, "componentQtyMilli");
                String uom = Data.str(l, "componentUom") == null ? "" : Data.str(l, "componentUom");
                if (start != null) byKey.merge(m + "|" + start.substring(0, 7) + "|" + uom, q, Long::sum);
                rows.add(Data.mapOf("source", "ACTIVITY", "code", n.number() + " " + Data.str(l, "id"), "wbs", Data.str(l, "wbs"), "material", m, "qtyMilli", q, "uom", uom, "needed", start, "status", "PLANNED"));
            }
        }
        List<Map<String, Object>> sums = new ArrayList<>();
        for (var e : byKey.entrySet()) { String[] k = e.getKey().split("\\|", -1); sums.add(Data.mapOf("material", k[0], "month", k[1], "uom", k[2], "qtyMilli", e.getValue())); }
        return Data.mapOf("project", projectNo, "rows", rows, "byMaterialAndMonth", sums, "note", "A requirement list for the planner. No requisition, planned order or reservation is created from it.");
    }

    // ---- PS-006

    /** Planned cost of an activity network by activity type and cost element: hours times the planned rate for internal and service work, the entered cost otherwise; activities without a type are counted apart. */
    public Map<String, Object> networkCost(String networkNo) {
        Doc n = ps().find(PsDocTypes.NETWORK, networkNo).orElseThrow(() -> new PlatformException.NotFound("Network " + networkNo + " does not exist."));
        Map<String, Long> byType = new TreeMap<>(), byElement = new TreeMap<>();
        long untyped = 0, untypedCost = 0, total = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(n.data())) {
            long hrs = Data.lng(l, "plannedHours"), rate = Data.lng(l, "ratePerHour"), entered = Data.lng(l, "cost");
            String type = Data.str(l, "activityType");
            long c = (type != null && (type.equals("INTERNAL") || type.equals("SERVICE")) && hrs > 0 && rate > 0) ? BigDecimal.valueOf(hrs).multiply(BigDecimal.valueOf(rate)).divide(BigDecimal.valueOf(1000), 0, RoundingMode.HALF_UP).longValueExact() : entered;
            if (c == 0 && hrs == 0) { continue; }
            if (type == null) { untyped++; untypedCost += c; }
            byType.merge(type == null ? "(not typed)" : type, c, Long::sum);
            byElement.merge(Data.str(l, "costElement") == null ? "(none)" : Data.str(l, "costElement"), c, Long::sum);
            total += c;
            rows.add(Data.mapOf("activity", Data.str(l, "id"), "name", Data.str(l, "name"), "type", type, "costElement", Data.str(l, "costElement"), "hours", plain(BigDecimal.valueOf(hrs).movePointLeft(3)), "cost", c));
        }
        return Data.mapOf("network", networkNo, "project", Data.str(n.data(), "project"), "rows", rows, "byType", byType, "byCostElement", byElement, "total", total, "untypedActivities", untyped, "untypedCost", untypedCost);
    }

    // ---- PS-024

    /**
     * Interest on the cost a project has funded: for each day the posted project cost to date less the net billed to date (never below zero), at the annual rate valid that day (the project's own row, else the company's),
     * on the day basis of the row, summed and rounded once to the minor unit. A day without a rate earns no interest and is counted. Management accounting: nothing is posted.
     */
    public Map<String, Object> interest(String projectNo, LocalDate from, LocalDate to) {
        Doc prj = project(projectNo);
        if (from == null || to == null || to.isBefore(from) || from.plusDays(1100).isBefore(to)) throw new PlatformException.Invalid("Give a window of at most 1100 days.");
        TreeMap<LocalDate, Long> costDelta = new TreeMap<>(), billDelta = new TreeMap<>();
        for (Doc c : ps().list(RecordStore.Query.of(PsDocTypes.COST).data("project", projectNo).limit(200000))) {
            if (!"POSTED".equals(c.status()) || c.docDate() == null) continue;
            costDelta.merge(c.docDate(), c.amount(), Long::sum);
        }
        for (ProjectBillingApi.Posted p : billing.posted(projectNo)) billDelta.merge(p.date(), p.net(), Long::sum);
        List<Doc> rates = new ArrayList<>();
        for (Doc r : ps().list(RecordStore.Query.of("ref." + PsW2.INTEREST_RATE).status("ACTIVE").limit(10000))) if (prj.companyCode().equals(Data.str(r.data(), "companyCode")) && (Data.str(r.data(), "project") == null || projectNo.equals(Data.str(r.data(), "project")))) rates.add(r);
        long cost = costDelta.headMap(from, false).values().stream().mapToLong(Long::longValue).sum(), billed = billDelta.headMap(from, false).values().stream().mapToLong(Long::longValue).sum();
        BigDecimal total = BigDecimal.ZERO;
        Map<String, BigDecimal> byMonth = new TreeMap<>();
        long noRateDays = 0, fundedDays = 0, peak = 0;
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            cost += costDelta.getOrDefault(day, 0L); billed += billDelta.getOrDefault(day, 0L);
            long funded = Math.max(0, cost - billed);
            peak = Math.max(peak, funded);
            if (funded == 0) continue;
            fundedDays++;
            Doc rate = null;
            for (Doc r : rates) {
                LocalDate vf = PsW2Validators.date(r.data(), "validFrom"), vt = PsW2Validators.date(r.data(), "validTo");
                if (day.isBefore(vf) || (vt != null && day.isAfter(vt))) continue;
                if (rate == null || (Data.str(r.data(), "project") != null && Data.str(rate.data(), "project") == null)) rate = r;
            }
            if (rate == null) { noRateDays++; continue; }
            BigDecimal d = BigDecimal.valueOf(funded).multiply(BigDecimal.valueOf(Data.lng(rate.data(), "annualBp"))).divide(BigDecimal.valueOf(10_000L * Long.parseLong(Data.str(rate.data(), "dayBasis"))), 12, RoundingMode.HALF_UP);
            total = total.add(d);
            byMonth.merge(day.toString().substring(0, 7), d, BigDecimal::add);
        }
        Map<String, Long> months = new LinkedHashMap<>();
        byMonth.forEach((k, v) -> months.put(k, v.setScale(0, RoundingMode.HALF_UP).longValueExact()));
        return Data.mapOf("project", projectNo, "currency", prj.currency(), "from", from.toString(), "to", to.toString(), "interest", total.setScale(0, RoundingMode.HALF_UP).longValueExact(), "byMonth", months, "peakFunded", peak, "fundedDays", fundedDays, "daysWithoutRate", noRateDays,
                "note", "Funded = posted project cost less net billed to date, never below zero. Interest is a management figure; nothing is posted and no rate ships with the product.");
    }
}
