package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.src.api.AssetFacts;
import com.alphaxine.alphavyne.src.api.ProcurementFacts;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Analytics over purchasing history joined with sourcing data (SRC-004, 006, 008, 010, 012): spend by supplier / category / month, spend under management, contract
 * compliance and maverick spend, savings (negotiated against realised), ESG and diversity reporting, the supplier 360 view, supplier shortlisting, should-cost and price
 * benchmarking. All figures are computed on request from released purchase orders and sourcing documents; nothing is stored except the alerts raised by the compliance scan.
 */
@Service
public class InsightService {
    private final SrcCore core;
    private final ProcurementFacts procurement;
    private final SupplierPerformanceService performance;

    private final List<AssetFacts> assets;

    public InsightService(SrcCore core, ProcurementFacts procurement, SupplierPerformanceService performance, List<AssetFacts> assets) {
        this.assets = assets;
        this.core = core;
        this.procurement = procurement;
        this.performance = performance;
    }

    // ---- categories ------------------------------------------------------------------------------------------------------------------------

    /** material -> category code, from the Admin Console category configuration. */
    public Map<String, String> categoryIndex() {
        Map<String, String> m = new HashMap<>();
        for (Doc c : core.refs(SrcDocTypes.CATEGORY)) for (String mat : SrcCore.csv(Data.str(c.data(), "materials"))) m.putIfAbsent(mat, c.number());
        return m;
    }

    private List<ProcurementFacts.OrderLine> lines(LocalDate from, LocalDate to, String company) {
        List<ProcurementFacts.OrderLine> out = new ArrayList<>();
        for (ProcurementFacts.OrderLine l : procurement.orderLines(from, to)) if (company == null || company.equals(l.company())) out.add(l);
        return out;
    }

    private static List<Map<String, Object>> top(Map<String, long[]> m, long total, String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        m.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0])).forEach(e -> out.add(Data.mapOf(key, e.getKey(), "ordered", e.getValue()[0], "invoiced", e.getValue()[1], "shareBp", SrcCore.bp(e.getValue()[0], total))));
        return out;
    }

    // ---- spend ------------------------------------------------------------------------------------------------------------------------------

    public Map<String, Object> spend(LocalDate from, LocalDate to, String company) {
        List<ProcurementFacts.OrderLine> ls = lines(from, to, company);
        Map<String, String> cat = categoryIndex();
        Map<String, long[]> byVendor = new LinkedHashMap<>(), byCat = new LinkedHashMap<>(), byMat = new LinkedHashMap<>(), byMonth = new TreeMap<>();
        long total = 0, invoiced = 0;
        Set<String> currencies = new LinkedHashSet<>();
        for (ProcurementFacts.OrderLine l : ls) {
            long inv = Qty.value(l.invoicedMilli(), l.unitPrice());
            total += l.value(); invoiced += inv; currencies.add(l.currency());
            for (Map.Entry<Map<String, long[]>, String> e : List.of(Map.entry(byVendor, l.vendor()), Map.entry(byCat, cat.getOrDefault(l.material(), "(uncategorised)")), Map.entry(byMat, l.material()),
                    Map.entry(byMonth, l.orderDate() == null ? "(undated)" : l.orderDate().toString().substring(0, 7)))) {
                long[] a = e.getKey().computeIfAbsent(e.getValue(), k -> new long[2]);
                a[0] += l.value(); a[1] += inv;
            }
        }
        List<Map<String, Object>> months = new ArrayList<>();
        byMonth.forEach((k, v) -> months.add(Data.mapOf("month", k, "ordered", v[0], "invoiced", v[1])));
        return Data.mapOf("from", from == null ? null : from.toString(), "to", to == null ? null : to.toString(), "company", company, "currencies", currencies, "mixedCurrencies", currencies.size() > 1, "lines", ls.size(),
                "totalOrdered", total, "totalInvoiced", invoiced, "byVendor", top(byVendor, total, "vendor"), "byCategory", top(byCat, total, "category"), "byMaterial", top(byMat, total, "material"), "byMonth", months);
    }

    // ---- contracts: coverage and compliance -----------------------------------------------------------------------------------------------

    private List<Doc> contractsCovering(String material, LocalDate on) {
        List<Doc> out = new ArrayList<>();
        for (Doc c : core.all(SrcDocTypes.CONTRACT)) {
            if (!List.of("ACTIVE", "EXPIRED").contains(c.status())) continue;
            if (on != null && (SrcCore.date(Data.str(c.data(), "validFrom")).isAfter(on) || SrcCore.date(Data.str(c.data(), "validTo")).isBefore(on))) continue;
            if (Data.lines(c.data()).stream().anyMatch(l -> material.equals(Data.str(l, "material")))) out.add(c);
        }
        return out;
    }

    private static Map<String, Object> contractLine(Doc c, String material) {
        return Data.lines(c.data()).stream().filter(l -> material.equals(Data.str(l, "material"))).findFirst().orElseThrow();
    }

    /** Spend against contracted terms: on-contract, maverick (a contract existed but was not used) and price deviations; plus contract utilisation. */
    public Map<String, Object> compliance(LocalDate from, LocalDate to, String company) {
        long tol = core.config().number(SrcConfigKeys.MAVERICK_TOL, "*");
        List<Map<String, Object>> findings = new ArrayList<>();
        long total = 0, onContract = 0, maverick = 0, covered = 0;
        Map<String, Long> usedQty = new HashMap<>();
        for (ProcurementFacts.OrderLine l : lines(from, to, company)) {
            total += l.value();
            List<Doc> cs = contractsCovering(l.material(), l.orderDate());
            if (l.contract() != null) {
                onContract += l.value(); covered += l.value();
                usedQty.merge(l.contract() + "|" + l.material(), l.qtyMilli(), Long::sum);
                Optional<Doc> c = core.store().find(SrcDocTypes.CONTRACT, l.contract());
                if (c.isPresent()) {
                    long agreed = Data.lng(contractLine(c.get(), l.material()), "price");
                    if (l.unitPrice() * 10_000 > agreed * (10_000 + tol)) findings.add(finding("PRICE_DEVIATION", l, "Ordered at " + l.unitPrice() + " against the contract price " + agreed + " of " + l.contract() + ".", (l.unitPrice() - agreed) * l.qtyMilli() / 1000));
                }
                continue;
            }
            if (cs.isEmpty()) continue;
            covered += l.value();
            boolean sameVendor = cs.stream().anyMatch(c -> l.vendor().equals(Data.str(c.data(), "vendor")));
            maverick += l.value();
            long best = cs.stream().mapToLong(c -> Data.lng(contractLine(c, l.material()), "price")).min().orElse(0);
            findings.add(finding(sameVendor ? "CONTRACT_NOT_REFERENCED" : "OFF_CONTRACT_VENDOR", l, (sameVendor ? "A contract with this vendor covers " : "A contract with another vendor covers ") + l.material() + " (" + cs.get(0).number() + ", price " + best + "); the order was placed without it.",
                    Math.max(0, (l.unitPrice() - best)) * l.qtyMilli() / 1000));
        }
        List<Map<String, Object>> utilisation = new ArrayList<>();
        for (Doc c : core.all(SrcDocTypes.CONTRACT, "ACTIVE")) for (Map<String, Object> cl : Data.lines(c.data())) {
            if (cl.get("maxQty") == null) continue;
            long max = Qty.milli(cl, "maxQty"), used = usedQty.getOrDefault(c.number() + "|" + Data.str(cl, "material"), 0L);
            utilisation.add(Data.mapOf("contract", c.number(), "vendor", Data.str(c.data(), "vendor"), "material", Data.str(cl, "material"), "maxQtyMilli", max, "orderedMilli", used, "utilisationBp", SrcCore.bp(used, max), "over", used > max));
            if (used > max) findings.add(Data.mapOf("type", "OVER_COMMITMENT", "po", "", "line", 0L, "vendor", Data.str(c.data(), "vendor"), "material", Data.str(cl, "material"), "value", 0L, "impact", 0L,
                    "message", "Orders of " + Data.str(cl, "material") + " exceed the maximum quantity of contract " + c.number() + "."));
        }
        return Data.mapOf("totalSpend", total, "onContractSpend", onContract, "maverickSpend", maverick, "spendOnCoveredMaterials", covered, "underManagementBp", SrcCore.bp(covered - maverick, total), "maverickBp", SrcCore.bp(maverick, total),
                "findings", findings, "utilisation", utilisation);
    }

    private static Map<String, Object> finding(String type, ProcurementFacts.OrderLine l, String msg, long impact) {
        return Data.mapOf("type", type, "po", l.po(), "line", l.line(), "vendor", l.vendor(), "material", l.material(), "value", l.value(), "impact", impact, "message", msg);
    }

    /** Raises an alert for each maverick order line and price deviation (once per finding). */
    @Transactional
    public Map<String, Object> scan(LocalDate from, LocalDate to, String actor) {
        int raised = 0;
        @SuppressWarnings("unchecked") List<Map<String, Object>> fs = (List<Map<String, Object>>) compliance(from, to, null).get("findings");
        for (Map<String, Object> f : fs) {
            if ("OVER_COMMITMENT".equals(f.get("type"))) continue;
            if (core.alert("MAVERICK_SPEND", String.valueOf(f.get("vendor")), f.get("po") + "/" + f.get("line"), String.valueOf(f.get("type")) + ": " + f.get("message"), actor).isPresent()) raised++;
        }
        return Data.mapOf("findings", fs.size(), "alertsRaised", raised);
    }

    // ---- savings -------------------------------------------------------------------------------------------------------------------------

    public Map<String, Object> savings() {
        List<Map<String, Object>> rows = new ArrayList<>();
        long negTotal = 0, realTotal = 0;
        Map<String, long[]> byCat = new LinkedHashMap<>();
        List<ProcurementFacts.OrderLine> all = procurement.orderLines(null, null);
        for (Doc s : core.all(SrcDocTypes.SAVING)) {
            if ("DRAFT".equals(s.status())) continue;
            long base = Data.lng(s.data(), "baselineUnitPrice"), neg = Data.lng(s.data(), "negotiatedUnitPrice");
            long annual = Qty.milli(s.data(), "annualQty");
            long negotiated = Qty.value(annual, base - neg);
            LocalDate start = SrcCore.date(Data.str(s.data(), "startDate"));
            long realised = 0, qty = 0;
            for (ProcurementFacts.OrderLine l : all) {
                if (!Data.str(s.data(), "vendor").equals(l.vendor()) || !Data.str(s.data(), "material").equals(l.material()) || l.orderDate() == null || l.orderDate().isBefore(start)) continue;
                realised += Qty.value(l.qtyMilli(), base - l.unitPrice()); qty += l.qtyMilli();
            }
            rows.add(Data.mapOf("saving", s.number(), "title", Data.str(s.data(), "title"), "status", s.status(), "category", Data.str(s.data(), "category"), "vendor", Data.str(s.data(), "vendor"), "material", Data.str(s.data(), "material"),
                    "baseline", base, "negotiatedPrice", neg, "annualQtyMilli", annual, "negotiated", negotiated, "orderedQtyMilli", qty, "realised", realised));
            negTotal += negotiated; realTotal += realised;
            long[] c = byCat.computeIfAbsent(Data.str(s.data(), "category") == null ? "(none)" : Data.str(s.data(), "category"), k -> new long[2]);
            c[0] += negotiated; c[1] += realised;
        }
        List<Map<String, Object>> cats = new ArrayList<>();
        byCat.forEach((k, v) -> cats.add(Data.mapOf("category", k, "negotiated", v[0], "realised", v[1])));
        return Data.mapOf("initiatives", rows, "negotiatedTotal", negTotal, "realisedTotal", realTotal, "byCategory", cats);
    }

    // ---- ESG and diversity -----------------------------------------------------------------------------------------------------------------

    /** Spend-weighted ESG and diversity figures for the enterprise and for each category. */
    public Map<String, Object> esg(LocalDate from, LocalDate to) {
        Map<String, String> cat = categoryIndex();
        Map<String, Doc> profiles = new HashMap<>();
        for (Doc p : core.all(SrcDocTypes.SUPPROFILE)) profiles.put(Data.str(p.data(), "vendor"), p);
        Map<String, Map<String, Long>> groups = new LinkedHashMap<>();
        for (ProcurementFacts.OrderLine l : lines(from, to, null)) {
            Doc p = profiles.get(l.vendor());
            for (String g : List.of("(enterprise)", cat.getOrDefault(l.material(), "(uncategorised)"))) {
                Map<String, Long> a = groups.computeIfAbsent(g, k -> new LinkedHashMap<>());
                a.merge("spend", l.value(), Long::sum);
                if (p == null) continue;
                a.merge("withProfile", l.value(), Long::sum);
                for (String flag : List.of("minorityOwned", "womenOwned", "smallEnterprise", "localSupplier")) if (Data.bool(p.data(), flag)) a.merge(flag, l.value(), Long::sum);
                if (p.data().get("localContentPct") != null) { a.merge("localContentWeighted", Data.lng(p.data(), "localContentPct") * l.value(), Long::sum); a.merge("localContentBase", l.value(), Long::sum); }
                if (p.data().get("carbonIntensity") != null) { a.merge("carbonKg", Data.lng(p.data(), "carbonIntensity") * l.value() / 1000, Long::sum); a.merge("carbonBase", l.value(), Long::sum); }
                if (p.data().get("esgScore") != null) { a.merge("esgWeighted", Data.lng(p.data(), "esgScore") * l.value(), Long::sum); a.merge("esgBase", l.value(), Long::sum); }
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        groups.forEach((g, a) -> {
            long spend = a.getOrDefault("spend", 0L);
            Map<String, Object> r = Data.mapOf("group", g, "spend", spend, "profileCoverageBp", SrcCore.bp(a.getOrDefault("withProfile", 0L), spend));
            for (String flag : List.of("minorityOwned", "womenOwned", "smallEnterprise", "localSupplier")) r.put(flag + "Bp", SrcCore.bp(a.getOrDefault(flag, 0L), spend));
            r.put("localContentPct", a.getOrDefault("localContentBase", 0L) == 0 ? null : (a.get("localContentWeighted") + a.get("localContentBase") / 2) / a.get("localContentBase"));
            r.put("esgScoreAvg", a.getOrDefault("esgBase", 0L) == 0 ? null : (a.get("esgWeighted") + a.get("esgBase") / 2) / a.get("esgBase"));
            r.put("estimatedEmissionsKg", a.getOrDefault("carbonKg", 0L)); r.put("carbonCoverageBp", SrcCore.bp(a.getOrDefault("carbonBase", 0L), spend));
            rows.add(r);
        });
        rows.sort(Comparator.comparing((Map<String, Object> m) -> !"(enterprise)".equals(m.get("group"))).thenComparing(m -> String.valueOf(m.get("group"))));
        return Data.mapOf("from", from == null ? null : from.toString(), "to", to == null ? null : to.toString(), "groups", rows,
                "note", "Figures cover only suppliers with a profile; coverage shows how much of the spend that is. Carbon figures are supplier-reported intensities times spend, an estimate.");
    }

    // ---- supplier 360 --------------------------------------------------------------------------------------------------------------------------

    public Map<String, Object> supplier360(String vendor) {
        if (!core.master().businessPartnerHasRole(vendor, "VENDOR")) throw new PlatformException.NotFound("Vendor " + vendor + " not found.");
        LocalDate from = core.today().minusMonths(Math.max(1, core.config().number(SrcConfigKeys.RISK_MONTHS, "*")));
        long spend = 0, invoiced = 0, openLines = 0;
        Set<String> pos = new LinkedHashSet<>();
        Map<String, long[]> mats = new LinkedHashMap<>();
        for (ProcurementFacts.OrderLine l : procurement.orderLines(from, null)) {
            if (!vendor.equals(l.vendor())) continue;
            spend += l.value(); invoiced += Qty.value(l.invoicedMilli(), l.unitPrice()); pos.add(l.po());
            if (l.receivedMilli() < l.qtyMilli()) openLines++;
            long[] a = mats.computeIfAbsent(l.material(), k -> new long[1]); a[0] += l.value();
        }
        List<Map<String, Object>> contracts = new ArrayList<>();
        for (Doc c : core.byField(SrcDocTypes.CONTRACT, "vendor", vendor)) contracts.add(Data.mapOf("contract", c.number(), "status", c.status(), "validTo", Data.str(c.data(), "validTo")));
        long events = core.all(SrcDocTypes.RFQ).stream().filter(e -> SourcingService.invitees(e).contains(vendor)).count();
        long bids = core.byField(SrcDocTypes.BID, "vendor", vendor).stream().filter(b -> !"DRAFT".equals(b.status())).count();
        long won = core.byField(SrcDocTypes.BID, "vendor", vendor).stream().filter(b -> "AWARDED".equals(b.status())).count();
        List<Map<String, Object>> docs = new ArrayList<>();
        for (Doc d : core.byField(SrcDocTypes.SUPDOC, "vendor", vendor)) docs.add(Data.mapOf("document", d.number(), "docType", Data.str(d.data(), "docType"), "status", d.status(), "validTo", Data.str(d.data(), "validTo")));
        long openQueries = core.byField(SrcDocTypes.SUPQUERY, "vendor", vendor).stream().filter(q -> !"CLOSED".equals(q.status())).count();
        long alerts = core.byField(SrcDocTypes.SRCALERT, "vendor", vendor).stream().filter(a -> "OPEN".equals(a.status())).count();
        Optional<Doc> prof = core.profile(vendor);
        Map<String, Object> out = Data.mapOf("vendor", vendor, "spendMonths", core.config().number(SrcConfigKeys.RISK_MONTHS, "*"), "spend", spend, "invoiced", invoiced, "orders", pos.size(), "openOrderLines", openLines,
                "topMaterials", mats.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0])).limit(5).map(e -> Data.mapOf("material", e.getKey(), "spend", e.getValue()[0])).toList(),
                "contracts", contracts, "eventsInvited", events, "bidsSubmitted", bids, "bidsWon", won, "documents", docs, "openQueries", openQueries, "openAlerts", alerts);
        prof.ifPresent(p -> out.put("profile", Data.mapOf("number", p.number(), "status", p.status(), "qualifiedUntil", Data.str(p.data(), "qualifiedUntil"), "country", Data.str(p.data(), "country"), "esgScore", p.data().get("esgScore"),
                "minorityOwned", Data.bool(p.data(), "minorityOwned"), "womenOwned", Data.bool(p.data(), "womenOwned"), "smallEnterprise", Data.bool(p.data(), "smallEnterprise"), "localSupplier", Data.bool(p.data(), "localSupplier"))));
        List<Map<String, Object>> eq = new ArrayList<>();
        long breakdowns = 0;
        for (AssetFacts f : assets) for (AssetFacts.SupplierAsset a : f.assetsOf(vendor)) {
            eq.add(Data.mapOf("equipment", a.equipment(), "name", a.name(), "category", a.category(), "plant", a.plant(), "status", a.status(), "breakdowns", a.breakdowns(), "openNotifications", a.openNotifications(), "lastBreakdown", a.lastBreakdown()));
            breakdowns += a.breakdowns();
        }
        out.put("assets", eq); out.put("assetBreakdowns", breakdowns);
        out.putAll(performance.standing(vendor));
        return out;
    }

    // ---- shortlist, should-cost, benchmark ---------------------------------------------------------------------------------------------------

    private long pts(String key) { return core.config().number(key, "*"); }

    private static Map<String, Object> factor(String name, long points, String detail) { return Data.mapOf("factor", name, "points", points, "detail", detail); }

    /**
     * Ranks candidate suppliers for a material or category from qualification, scorecard, risk and track record. Plain rules whose points are configuration (src.shortlist.*), shown
     * as a list of factors that add up to the score. Not machine learning; it ranks the supplier base the company already holds, it does not discover new suppliers (A-27).
     */
    public List<Map<String, Object>> shortlist(String material, String category, int limit) {
        Map<String, String> cat = categoryIndex();
        String cc = category != null ? category : material == null ? null : cat.get(material);
        Set<String> suppliedBefore = new LinkedHashSet<>();
        if (material != null) for (ProcurementFacts.OrderLine l : procurement.orderLines(null, null)) if (material.equals(l.material())) suppliedBefore.add(l.vendor());
        Set<String> contracted = new LinkedHashSet<>();
        if (material != null) for (Doc c : contractsCovering(material, core.today())) contracted.add(Data.str(c.data(), "vendor"));
        List<Map<String, Object>> out = new ArrayList<>();
        long pQual = pts(SrcConfigKeys.SL_QUALIFIED), pPend = pts(SrcConfigKeys.SL_PENDING), pSusp = pts(SrcConfigKeys.SL_SUSPENDED), pCat = pts(SrcConfigKeys.SL_CATEGORY), pPrior = pts(SrcConfigKeys.SL_SUPPLIED),
                pContract = pts(SrcConfigKeys.SL_CONTRACT), pScore = pts(SrcConfigKeys.SL_SCORECARD_PCT), pHigh = pts(SrcConfigKeys.SL_HIGH_RISK), pMed = pts(SrcConfigKeys.SL_MEDIUM_RISK), pComp = pts(SrcConfigKeys.SL_COMPLIANCE);
        for (Doc p : core.all(SrcDocTypes.SUPPROFILE)) {
            String v = Data.str(p.data(), "vendor");
            if ("BLOCKED".equals(p.status())) continue;
            List<String> why = new ArrayList<>();
            List<Map<String, Object>> factors = new ArrayList<>();
            long score = 0;
            if ("QUALIFIED".equals(p.status())) { score += pQual; why.add("qualified"); factors.add(factor("qualification", pQual, "profile is QUALIFIED")); }
            else if ("PENDING".equals(p.status())) { score += pPend; why.add("qualification pending"); factors.add(factor("qualification", pPend, "qualification pending")); }
            else { score += pSusp; why.add("suspended"); factors.add(factor("qualification", pSusp, "profile is " + p.status())); }
            boolean inCat = cc != null && cc.equals(Data.str(p.data(), "category"));
            if (inCat) { score += pCat; why.add("category " + cc); factors.add(factor("category", pCat, "supplier category is " + cc)); }
            if (suppliedBefore.contains(v)) { score += pPrior; why.add("has supplied " + material + " before"); factors.add(factor("track record", pPrior, "has delivered " + material + " before")); }
            if (contracted.contains(v)) { score += pContract; why.add("holds a contract for " + material); factors.add(factor("contract", pContract, "holds an active contract covering " + material)); }
            if ((material != null || cc != null) && !inCat && !suppliedBefore.contains(v) && !contracted.contains(v)) continue;   // not relevant to what is being sourced
            Optional<Doc> sc = performance.latestScorecard(v);
            if (sc.isPresent()) { long overall = Data.lng(sc.get().data(), "overall"), pt = overall * pScore / 100; score += pt; why.add("scorecard " + Data.str(sc.get().data(), "tier") + " (" + overall + ")"); factors.add(factor("scorecard", pt, "overall " + overall + " x " + pScore + "%, tier " + Data.str(sc.get().data(), "tier"))); }
            Optional<Doc> rk = performance.latestRisk(v);
            if (rk.isPresent()) {
                String t = Data.str(rk.get().data(), "tier");
                if ("HIGH".equals(t)) { score += pHigh; why.add("HIGH risk"); factors.add(factor("risk", pHigh, "risk tier HIGH")); }
                else if ("MEDIUM".equals(t)) { score += pMed; why.add("medium risk"); factors.add(factor("risk", pMed, "risk tier MEDIUM")); }
                else { why.add("low risk"); factors.add(factor("risk", 0, "risk tier LOW")); }
            }
            if (Data.bool(p.data(), "complianceFlag")) { score += pComp; why.add("open compliance concern"); factors.add(factor("compliance", pComp, "open compliance concern on the profile")); }
            out.add(Data.mapOf("vendor", v, "score", score, "status", p.status(), "reasons", why, "factors", factors));
        }
        out.sort(Comparator.comparingLong((Map<String, Object> m) -> -Data.lng(m, "score")).thenComparing(m -> String.valueOf(m.get("vendor"))));
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    /** Price per unit from a cost build-up: (material + conversion) with overhead and margin on top, plus logistics, all in basis points on integers. */
    public Map<String, Object> shouldCost(long materialCost, long conversionCost, long overheadBp, long marginBp, long logisticsBp) {
        if (materialCost < 0 || conversionCost < 0 || overheadBp < 0 || marginBp < 0 || logisticsBp < 0) throw new PlatformException.Invalid("Costs and percentages cannot be negative.");
        long base = materialCost + conversionCost;
        long overhead = (base * overheadBp + 5_000) / 10_000;
        long margin = ((base + overhead) * marginBp + 5_000) / 10_000;
        long logistics = ((base + overhead + margin) * logisticsBp + 5_000) / 10_000;
        return Data.mapOf("materialCost", materialCost, "conversionCost", conversionCost, "overhead", overhead, "margin", margin, "logistics", logistics, "shouldCost", base + overhead + margin + logistics);
    }

    /** Where an offered unit price stands against what was paid and contracted before for the material. */
    public Map<String, Object> benchmark(String material, Long offered) {
        List<Long> prices = new ArrayList<>();
        long qty = 0, val = 0;
        Long last = null; LocalDate lastDate = null;
        for (ProcurementFacts.OrderLine l : procurement.orderLines(null, null)) {
            if (!material.equals(l.material())) continue;
            prices.add(l.unitPrice()); qty += l.qtyMilli(); val += l.value();
            if (lastDate == null || (l.orderDate() != null && !l.orderDate().isBefore(lastDate))) { last = l.unitPrice(); lastDate = l.orderDate(); }
        }
        List<Long> contractPrices = new ArrayList<>();
        for (Doc c : core.all(SrcDocTypes.CONTRACT)) if (List.of("ACTIVE", "EXPIRED").contains(c.status())) for (Map<String, Object> l : Data.lines(c.data())) if (material.equals(Data.str(l, "material"))) contractPrices.add(Data.lng(l, "price"));
        java.util.Collections.sort(prices);
        List<Long> awarded = awardedPrices(material);
        Map<String, Object> out = Data.mapOf("material", material, "samples", prices.size(), "contractPrices", contractPrices, "awardedPrices", awarded);
        if (!awarded.isEmpty()) out.put("lastAwardedPrice", awarded.get(awarded.size() - 1));
        if (!prices.isEmpty()) {
            long median = prices.size() % 2 == 1 ? prices.get(prices.size() / 2) : (prices.get(prices.size() / 2 - 1) + prices.get(prices.size() / 2) + 1) / 2;
            out.put("min", prices.get(0)); out.put("median", median); out.put("max", prices.get(prices.size() - 1)); out.put("last", last); out.put("weightedAverage", qty == 0 ? 0 : val * 1000 / qty);
            if (offered != null) {
                long dev = (offered - median) * 10_000 / Math.max(1, median);
                out.put("offered", offered); out.put("deviationFromMedianBp", dev); out.put("verdict", dev > 1_000 ? "ABOVE_HISTORY" : dev < -2_000 ? "FAR_BELOW_HISTORY_CHECK_SCOPE" : "IN_RANGE");
            }
        } else out.put("verdict", "NO_HISTORY");
        return out;
    }

    /** Unit prices of the awarded bids of past events for the material, oldest award first (historical award data). */
    private List<Long> awardedPrices(String material) {
        List<Long> out = new ArrayList<>();
        List<Doc> events = new ArrayList<>(core.all(SrcDocTypes.RFQ).stream().filter(r -> "AWARDED".equals(r.status()) && Data.str(r.data(), "awardedBid") != null).toList());
        events.sort(Comparator.comparing(Doc::createdAt));
        for (Doc r : events) {
            Optional<Doc> bid = core.store().find(SrcDocTypes.BID, Data.str(r.data(), "awardedBid"));
            if (bid.isEmpty()) continue;
            for (Map<String, Object> rl : Data.lines(r.data())) {
                if (!material.equals(Data.str(rl, "material"))) continue;
                for (Map<String, Object> bl : Data.lines(bid.get().data())) if (Data.lng(bl, "rfqLine") == Data.lng(rl, "lineNo")) out.add(Data.lng(bl, "unitPrice"));
            }
        }
        return out;
    }

    /** Benchmark of every priced line of every submitted bid of an event. */
    public List<Map<String, Object>> benchmarkBids(String rfq) {
        Doc e = core.store().find(SrcDocTypes.RFQ, rfq).orElseThrow(() -> new PlatformException.NotFound("Event " + rfq + " not found."));
        Map<Long, String> mats = new HashMap<>();
        for (Map<String, Object> l : Data.lines(e.data())) mats.put(Data.lng(l, "lineNo"), Data.str(l, "material"));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc b : core.byField(SrcDocTypes.BID, "rfq", rfq)) {
            if ("DRAFT".equals(b.status()) || "WITHDRAWN".equals(b.status())) continue;
            for (Map<String, Object> l : Data.lines(b.data())) {
                String m = mats.get(Data.lng(l, "rfqLine"));
                Map<String, Object> bm = benchmark(m, Data.lng(l, "unitPrice"));
                out.add(Data.mapOf("bid", b.number(), "vendor", Data.str(b.data(), "vendor"), "line", Data.lng(l, "rfqLine"), "material", m, "offered", Data.lng(l, "unitPrice"), "median", bm.get("median"), "deviationBp", bm.get("deviationFromMedianBp"), "verdict", bm.get("verdict")));
            }
        }
        return out;
    }
}
