package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.PoReleaseGuard;
import com.alphaxine.alphavyne.mm.internal.config.MmMaterialsConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.src.api.QualityFacts;
import com.alphaxine.alphavyne.src.api.SupplierStanding;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Vendor evaluation in Materials (MM-003). The scorecard (on-time-in-full, quality, responsiveness) and the risk snapshot are the sourcing module's, read through
 * {@link SupplierStanding}; nothing is recomputed or duplicated here. What Materials adds is the use of that standing: a ranking, a verdict against configured thresholds
 * (tier, risk, open severe non-conformances) and the check when a purchase order is released (config {@code mm.vendor.gate}: OFF, WARN or BLOCK).
 */
@Service
public class VendorEvaluationService implements PoReleaseGuard {
    public record Verdict(String level, List<String> reasons) {}

    private static final List<String> TIERS = List.of("A", "B", "C"), RISKS = List.of("LOW", "MEDIUM", "HIGH");
    private final SupplierStanding standings;
    private final QualityFacts quality;
    private final ConfigApi config;

    public VendorEvaluationService(SupplierStanding standings, QualityFacts quality, ConfigApi config) { this.standings = standings; this.quality = quality; this.config = config; }

    private String mode() { String m = config.string(MmMaterialsConfigKeys.VENDOR_GATE, null); return m == null ? "OFF" : m.trim().toUpperCase(java.util.Locale.ROOT); }

    /** Reasons the vendor is below the thresholds, whatever the gate mode (empty = acceptable). */
    public List<String> shortfalls(String vendor) {
        List<String> r = new ArrayList<>();
        Optional<SupplierStanding.Standing> s = standings.of(vendor);
        String minTier = config.string(MmMaterialsConfigKeys.VENDOR_MIN_TIER, null), maxRisk = config.string(MmMaterialsConfigKeys.VENDOR_MAX_RISK, null);
        if (s.isEmpty() || s.get().scorecardTier() == null) {
            if (config.bool(MmMaterialsConfigKeys.VENDOR_REQUIRE, null)) r.add("Vendor " + vendor + " has no current scorecard.");
        } else if (TIERS.indexOf(s.get().scorecardTier()) > TIERS.indexOf(minTier == null ? "C" : minTier.trim().toUpperCase(java.util.Locale.ROOT))) {
            r.add("Scorecard tier " + s.get().scorecardTier() + " (" + s.get().scorecardOverall() + "/100) is below the minimum " + minTier + ".");
        }
        if (s.isPresent() && s.get().riskTier() != null && RISKS.indexOf(s.get().riskTier()) > RISKS.indexOf(maxRisk == null ? "HIGH" : maxRisk.trim().toUpperCase(java.util.Locale.ROOT))) {
            r.add("Risk tier " + s.get().riskTier() + " (score " + s.get().riskScore() + ") is above the maximum " + maxRisk + ".");
        }
        long severe = quality.nonConformances(vendor).stream().filter(n -> !"CLOSED".equals(n.status()) && ("HIGH".equals(n.severity()) || "CRITICAL".equals(n.severity()))).count();
        if (severe > 0) r.add(severe + " open severe non-conformance(s).");
        return r;
    }

    public Verdict verdict(String vendor) {
        List<String> r = shortfalls(vendor);
        String m = mode();
        return new Verdict(r.isEmpty() || "OFF".equals(m) ? "OK" : "BLOCK".equals(m) ? "BLOCK" : "WARN", r);
    }

    /** The standing of one vendor as one view: the sourcing scorecard and risk, open non-conformances, and the verdict now in force. */
    public Map<String, Object> evaluation(String vendor) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("vendor", vendor);
        standings.of(vendor).ifPresent(s -> m.put("standing", s));
        m.put("openNonConformances", quality.nonConformances(vendor).stream().filter(n -> !"CLOSED".equals(n.status())).count());
        Verdict v = verdict(vendor);
        m.put("gateMode", mode()); m.put("verdict", v.level()); m.put("reasons", v.reasons()); m.put("shortfalls", shortfalls(vendor));
        return m;
    }

    /** Vendors with a standing, best scorecard first (unscored last), each with its shortfalls. */
    public List<Map<String, Object>> ranking() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (SupplierStanding.Standing s : standings.all()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("vendor", s.vendor()); m.put("scorecardTier", s.scorecardTier()); m.put("overall", s.scorecardOverall()); m.put("riskTier", s.riskTier()); m.put("riskScore", s.riskScore()); m.put("flags", s.flags());
            m.put("shortfalls", shortfalls(s.vendor()));
            out.add(m);
        }
        out.sort(Comparator.comparing((Map<String, Object> m) -> m.get("overall") == null ? Long.MIN_VALUE : -(Long) m.get("overall")).thenComparing(m -> String.valueOf(m.get("vendor"))));
        return out;
    }

    @Override
    public List<String> check(Doc po) {
        Verdict v = verdict(Data.str(po.data(), "vendor"));
        if ("BLOCK".equals(v.level())) throw new PlatformException.Conflict("Vendor " + Data.str(po.data(), "vendor") + " does not meet the vendor evaluation thresholds: " + String.join(" ", v.reasons()) + " (config " + MmMaterialsConfigKeys.VENDOR_GATE + ").");
        return v.reasons().stream().filter(x -> "WARN".equals(v.level())).toList();
    }
}
