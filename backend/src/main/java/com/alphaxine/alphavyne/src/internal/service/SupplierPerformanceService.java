package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.src.api.ProcurementFacts;
import com.alphaxine.alphavyne.src.api.QualityFacts;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Supplier scorecards (SRC-014: on-time-in-full delivery, quality acceptance, responsiveness to invitations, overall score and tier) and continuous risk scoring
 * (SRC-007: financial health, country, ESG / compliance and single-source dependency, with an alert when the tier changes). Both run on demand and keep their history;
 * a scheduler that runs them periodically does not exist yet.
 */
@Service
public class SupplierPerformanceService {
    private final SrcCore core;
    private final ProcurementFacts procurement;
    private final QualityFacts quality;

    public SupplierPerformanceService(SrcCore core, ProcurementFacts procurement, QualityFacts quality) {
        this.core = core;
        this.procurement = procurement;
        this.quality = quality;
    }

    // ---- scorecard --------------------------------------------------------------------------------------------------------------------------

    public record Weights3(long a, long b, long c) {}

    Weights3 perfWeights() {
        Weights3 w = new Weights3(core.config().number(SrcConfigKeys.PERF_OTIF, "*"), core.config().number(SrcConfigKeys.PERF_QUALITY, "*"), core.config().number(SrcConfigKeys.PERF_RESPONSE, "*"));
        if (w.a() < 0 || w.b() < 0 || w.c() < 0 || w.a() + w.b() + w.c() != 10_000) throw new PlatformException.Invalid("The scorecard weights (config src.perf.weight_*) must add up to 10000 basis points; they are " + w.a() + " + " + w.b() + " + " + w.c() + ".");
        return w;
    }

    /** Scorecards for every supplier with data in the period (or just one vendor). Previous current scorecards of the vendor become SUPERSEDED. */
    @Transactional
    public List<Doc> runScorecards(LocalDate from, LocalDate to, String onlyVendor, String actor) {
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give a period: 'from' and 'to' dates, 'to' not before 'from'.");
        Weights3 w = perfWeights();
        LocalDate today = core.today();
        Map<String, long[]> otif = new HashMap<>();          // vendor -> {due, otif, late}
        for (ProcurementFacts.OrderLine l : procurement.orderLines(null, null)) {
            if (l.deliveryDate() == null || l.deliveryDate().isBefore(from) || l.deliveryDate().isAfter(to) || l.deliveryDate().isAfter(today)) continue;
            long[] c = otif.computeIfAbsent(l.vendor(), k -> new long[3]);
            c[0]++;
            if (l.firstFullReceipt() != null && !l.firstFullReceipt().isAfter(l.deliveryDate())) c[1]++; else c[2]++;
        }
        Map<String, long[]> qual = new HashMap<>();          // vendor -> {inspectedQty, acceptedQty}
        for (QualityFacts.ReceiptLot lot : quality.receiptLots(from, to)) {
            if ("IN_INSPECTION".equals(lot.status())) continue;
            Optional<String> v = procurement.vendorOfReceipt(lot.reference());
            if (v.isEmpty()) continue;
            long[] c = qual.computeIfAbsent(v.get(), k -> new long[2]);
            c[0] += lot.qtyMilli();
            if (!"REJECTED".equals(lot.status())) c[1] += lot.qtyMilli();
        }
        Map<String, long[]> resp = new HashMap<>();          // vendor -> {invited, responded}
        for (Doc e : core.all(SrcDocTypes.RFQ)) {
            if (!List.of("PUBLISHED", "CLOSED", "AWARDED", "COMPLETED").contains(e.status())) continue;
            LocalDate deadline = SrcCore.date(Data.str(e.data(), "deadline"));
            if (deadline.isBefore(from) || deadline.isAfter(to)) continue;
            for (String v : SourcingService.invitees(e)) {
                long[] c = resp.computeIfAbsent(v, k -> new long[2]);
                c[0]++;
                boolean answered = false;
                for (Doc b : core.byField(SrcDocTypes.BID, "rfq", e.number())) if (v.equals(Data.str(b.data(), "vendor")) && List.of("SUBMITTED", "AWARDED", "REJECTED").contains(b.status()) && !b.docDate().isAfter(deadline)) answered = true;
                for (Doc r : core.byField(SrcDocTypes.RFXRESP, "rfq", e.number())) if (v.equals(Data.str(r.data(), "vendor")) && !"DRAFT".equals(r.status())) answered = true;
                if (answered) c[1]++;
            }
        }
        Set<String> vendors = new LinkedHashSet<>();
        vendors.addAll(otif.keySet()); vendors.addAll(qual.keySet()); vendors.addAll(resp.keySet());
        if (onlyVendor != null) { vendors.retainAll(Set.of(onlyVendor)); }
        List<Doc> out = new ArrayList<>();
        long tierA = core.config().number(SrcConfigKeys.PERF_A, "*"), tierB = core.config().number(SrcConfigKeys.PERF_B, "*");
        for (String v : vendors.stream().sorted().toList()) {
            long[] o = otif.get(v), q = qual.get(v), r = resp.get(v);
            Long qm = quality.supplierQualityBp(v, from, to).orElse(null);   // QM-008: acceptance by quantity less the deductions for non-conformances
            Long ob = o == null || o[0] == 0 ? null : SrcCore.bp(o[1], o[0]), qb = qm != null ? qm : q == null || q[0] == 0 ? null : SrcCore.bp(q[1], q[0]), rb = r == null || r[0] == 0 ? null : SrcCore.bp(r[1], r[0]);
            long wsum = 0, acc = 0;
            if (ob != null) { wsum += w.a(); acc += w.a() * ob; }
            if (qb != null) { wsum += w.b(); acc += w.b() * qb; }
            if (rb != null) { wsum += w.c(); acc += w.c() * rb; }
            if (wsum == 0) continue;
            long overall = (acc * 100 / wsum + 5_000) / 10_000;   // basis points weighted over the parts with data, then to 0..100
            String tier = overall >= tierA ? "A" : overall >= tierB ? "B" : "C";
            List<String> flags = new ArrayList<>();
            if (o != null && o[2] >= 3) flags.add("LATE_OR_SHORT_DELIVERIES: " + o[2]);
            long highNcr = quality.nonConformances(v).stream().filter(n -> !"CLOSED".equals(n.status()) && ("HIGH".equals(n.severity()) || "CRITICAL".equals(n.severity()))).count();
            if (highNcr > 0) flags.add("OPEN_SEVERE_NCR: " + highNcr);
            for (Doc old : core.byField(SrcDocTypes.SCORECARD, "vendor", v)) if ("CURRENT".equals(old.status())) core.save(old.withStatus("SUPERSEDED"), actor);
            Map<String, Object> data = Data.mapOf("vendor", v, "from", from.toString(), "to", to.toString(), "overall", overall, "tier", tier, "flags", flags);
            if (ob != null) data.put("otifBp", ob);
            if (qb != null) data.put("qualityBp", qb);
            if (rb != null) data.put("responseBp", rb);
            data.put("basis", Data.mapOf("linesDue", o == null ? 0L : o[0], "linesOtif", o == null ? 0L : o[1], "inspectedMilli", q == null ? 0L : q[0], "acceptedMilli", q == null ? 0L : q[1], "invited", r == null ? 0L : r[0], "responded", r == null ? 0L : r[1]));
            out.add(core.insert(SrcDocTypes.SCORECARD, "CURRENT", null, v, null, 0, data, actor));
        }
        return out;
    }

    public Optional<Doc> latestScorecard(String vendor) {
        return core.byField(SrcDocTypes.SCORECARD, "vendor", vendor).stream().filter(d -> "CURRENT".equals(d.status())).findFirst();
    }

    // ---- risk -----------------------------------------------------------------------------------------------------------------------------------

    /** Single-source dependency in percent for each vendor: the part of its spend that is on materials where it has at least the configured share of all spend. */
    Map<String, Long> dependency(LocalDate from) {
        long share = core.config().number(SrcConfigKeys.SINGLE_SHARE, "*");
        Map<String, Long> matTotal = new HashMap<>();
        Map<String, Map<String, Long>> matVendor = new HashMap<>();
        Map<String, Long> vendorTotal = new HashMap<>();
        for (ProcurementFacts.OrderLine l : procurement.orderLines(from, null)) {
            matTotal.merge(l.material(), l.value(), Long::sum);
            matVendor.computeIfAbsent(l.material(), k -> new HashMap<>()).merge(l.vendor(), l.value(), Long::sum);
            vendorTotal.merge(l.vendor(), l.value(), Long::sum);
        }
        Map<String, Long> sole = new HashMap<>();
        matVendor.forEach((m, byV) -> byV.forEach((v, val) -> { if (matTotal.get(m) > 0 && val * 100 >= share * matTotal.get(m)) sole.merge(v, val, Long::sum); }));
        Map<String, Long> out = new HashMap<>();
        vendorTotal.forEach((v, tot) -> out.put(v, tot <= 0 ? 0L : (sole.getOrDefault(v, 0L) * 100 + tot / 2) / tot));
        return out;
    }

    /** Recomputes the risk of every supplier with a profile or spend; raises an alert when a tier changed since the last snapshot. */
    @Transactional
    public List<Doc> refreshRisk(String actor) {
        long wf = core.config().number(SrcConfigKeys.RISK_FIN, "*"), wg = core.config().number(SrcConfigKeys.RISK_GEO, "*"), we = core.config().number(SrcConfigKeys.RISK_ESG, "*"), ws = core.config().number(SrcConfigKeys.RISK_SINGLE, "*");
        if (wf < 0 || wg < 0 || we < 0 || ws < 0 || wf + wg + we + ws != 10_000) throw new PlatformException.Invalid("The risk weights (config src.risk.weight_*) must add up to 10000 basis points; they are " + wf + " + " + wg + " + " + we + " + " + ws + ".");
        long medium = core.config().number(SrcConfigKeys.RISK_MEDIUM, "*"), high = core.config().number(SrcConfigKeys.RISK_HIGH, "*");
        LocalDate from = core.today().minusMonths(Math.max(1, core.config().number(SrcConfigKeys.RISK_MONTHS, "*")));
        Map<String, Long> dep = dependency(from);
        Set<String> vendors = new LinkedHashSet<>(dep.keySet());
        for (Doc p : core.all(SrcDocTypes.SUPPROFILE)) vendors.add(Data.str(p.data(), "vendor"));
        List<Doc> out = new ArrayList<>();
        for (String v : vendors.stream().sorted().toList()) {
            Optional<Doc> prof = core.profile(v);
            List<String> notes = new ArrayList<>();
            long fin = 50, geo = 40, esg = 50;
            if (prof.isPresent() && prof.get().data().get("financialScore") != null) fin = 100 - Data.lng(prof.get().data(), "financialScore"); else notes.add("no financial assessment (neutral 50 used)");
            String country = prof.map(p -> Data.str(p.data(), "country")).orElse(null);
            Optional<Doc> cr = core.ref(SrcDocTypes.R_COUNTRY_RISK, country);
            if (cr.isPresent()) geo = Data.lng(cr.get().data(), "riskScore"); else notes.add("country not rated (neutral 40 used)");
            if (prof.isPresent() && prof.get().data().get("esgScore") != null) esg = 100 - Data.lng(prof.get().data(), "esgScore"); else notes.add("no ESG score (neutral 50 used)");
            if (prof.isPresent() && Data.bool(prof.get().data(), "complianceFlag")) { esg = Math.min(100, esg + 25); notes.add("open compliance concern"); }
            long expiredDocs = core.byField(SrcDocTypes.SUPDOC, "vendor", v).stream().filter(d -> "EXPIRED".equals(d.status())).count();
            if (expiredDocs > 0) { esg = Math.min(100, esg + Math.min(30, expiredDocs * 15)); notes.add(expiredDocs + " expired supplier document(s)"); }
            long single = dep.getOrDefault(v, 0L);
            if (single >= 50) notes.add(single + "% of the spend is on materials this supplier alone provides");
            long score = (wf * fin + wg * geo + we * esg + ws * single + 5_000) / 10_000;
            String tier = score >= high ? "HIGH" : score >= medium ? "MEDIUM" : "LOW";
            Optional<Doc> prev = core.byField(SrcDocTypes.RISKSNAP, "vendor", v).stream().filter(d -> "CURRENT".equals(d.status())).findFirst();
            prev.ifPresent(p -> core.save(p.withStatus("SUPERSEDED"), actor));
            Map<String, Object> signals = Data.mapOf("financial", fin, "country", geo, "esgCompliance", esg, "singleSource", single);
            Doc snap = core.insert(SrcDocTypes.RISKSNAP, "CURRENT", null, v, null, 0, Data.mapOf("vendor", v, "score", score, "tier", tier, "signals", signals, "notes", notes, "asOf", core.today().toString()), actor);
            out.add(snap);
            if (prev.isPresent() && !tier.equals(Data.str(prev.get().data(), "tier"))) {
                core.alert("RISK_TIER_CHANGE", v, snap.number(), "Risk tier of vendor " + v + " changed from " + Data.str(prev.get().data(), "tier") + " to " + tier + " (score " + score + ").", actor);
            }
            prof.ifPresent(p -> core.save(p.put("riskTier", tier).put("riskScore", score), actor));
        }
        return out;
    }

    public Optional<Doc> latestRisk(String vendor) {
        return core.byField(SrcDocTypes.RISKSNAP, "vendor", vendor).stream().filter(d -> "CURRENT".equals(d.status())).findFirst();
    }

    public List<Map<String, Object>> riskOverview() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : core.all(SrcDocTypes.RISKSNAP, "CURRENT")) out.add(Data.mapOf("vendor", Data.str(d.data(), "vendor"), "score", Data.lng(d.data(), "score"), "tier", Data.str(d.data(), "tier"), "signals", d.data().get("signals"), "notes", d.data().get("notes"), "asOf", Data.str(d.data(), "asOf")));
        out.sort(Comparator.comparingLong((Map<String, Object> m) -> -Data.lng(m, "score")).thenComparing(m -> String.valueOf(m.get("vendor"))));
        return out;
    }

    /** Scorecard and risk as one view (sorted by vendor), for lists and the supplier 360. */
    public Map<String, Object> standing(String vendor) {
        Map<String, Object> m = new LinkedHashMap<>();
        latestScorecard(vendor).ifPresent(s -> m.put("scorecard", Data.mapOf("overall", Data.lng(s.data(), "overall"), "tier", Data.str(s.data(), "tier"), "from", Data.str(s.data(), "from"), "to", Data.str(s.data(), "to"), "flags", s.data().get("flags"),
                "otifBp", s.data().get("otifBp"), "qualityBp", s.data().get("qualityBp"), "responseBp", s.data().get("responseBp"))));
        latestRisk(vendor).ifPresent(r -> m.put("risk", Data.mapOf("score", Data.lng(r.data(), "score"), "tier", Data.str(r.data(), "tier"), "asOf", Data.str(r.data(), "asOf"), "notes", r.data().get("notes"))));
        return m;
    }
}
