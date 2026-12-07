package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.ExternalRiskProvider;
import com.alphaxine.alphavyne.mm.internal.config.MmMaterialsConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.src.api.ProcurementFacts;
import com.alphaxine.alphavyne.src.api.SupplierStanding;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/**
 * Supplier-risk scoring (MM-008), rule based: three signals on a 0 to 100 scale (higher is riskier), combined with configured weights. Performance risk is 100 minus the
 * sourcing scorecard (delivery, quality, responsiveness; open severe-non-conformance flags add), sourcing risk is the SRC risk snapshot (financial health, country, ESG, single
 * source), and the external signal comes from the {@link ExternalRiskProvider} (geopolitical / logistics exposure; the STUB reads typed-in signals). A missing signal is left out and
 * the other weights are renormalised; the drivers say what was and was not available. Exposure is the open order value with the vendor.
 */
@Service
public class SupplierRiskService {
    private final SupplierStanding standings;
    private final ProcurementFacts procurement;
    private final ConfigApi config;
    private final List<ExternalRiskProvider> providers;

    public SupplierRiskService(SupplierStanding standings, ProcurementFacts procurement, ConfigApi config, List<ExternalRiskProvider> providers) { this.standings = standings; this.procurement = procurement; this.config = config; this.providers = providers; }

    private ExternalRiskProvider provider() {
        String id = config.string(MmMaterialsConfigKeys.RISK_PROVIDER, null);
        return providers.stream().filter(p -> p.id().equalsIgnoreCase(id)).findFirst().orElseThrow(() -> new PlatformException.Invalid("No external risk provider '" + id + "' is installed (config " + MmMaterialsConfigKeys.RISK_PROVIDER + ")."));
    }

    public Map<String, Object> score(String vendor) {
        long wp = config.number(MmMaterialsConfigKeys.RISK_W_PERF, null), ws = config.number(MmMaterialsConfigKeys.RISK_W_SRC, null), we = config.number(MmMaterialsConfigKeys.RISK_W_EXT, null);
        if (wp < 0 || ws < 0 || we < 0 || wp + ws + we != 10_000) throw new PlatformException.Invalid("The supplier-risk weights (config mm.supplierrisk.weight_*) must add up to 10000 basis points; they are " + wp + " + " + ws + " + " + we + ".");
        Optional<SupplierStanding.Standing> st = standings.of(vendor);
        List<String> drivers = new ArrayList<>();
        Long perf = null, src = null, ext = null;
        if (st.isPresent() && st.get().scorecardOverall() != null) {
            long p = 100 - st.get().scorecardOverall();
            for (String f : st.get().flags()) { if (f.startsWith("OPEN_SEVERE_NCR")) { p = Math.min(100, p + 15); drivers.add("open severe non-conformance raises performance risk"); } else drivers.add(f); }
            perf = p; drivers.add("scorecard " + st.get().scorecardOverall() + "/100 (tier " + st.get().scorecardTier() + ")");
        } else drivers.add("no scorecard (performance signal left out)");
        if (st.isPresent() && st.get().riskScore() != null) { src = st.get().riskScore(); drivers.add("sourcing risk " + src + " (" + st.get().riskTier() + ")"); drivers.addAll(st.get().riskNotes()); } else drivers.add("no sourcing risk snapshot (signal left out)");
        ExternalRiskProvider prov = provider();
        Optional<ExternalRiskProvider.Signal> sig;
        try { sig = prov.assess(vendor); } catch (RuntimeException e) { throw new PlatformException.Invalid("The external risk provider " + prov.id() + " failed: " + e.getMessage()); }
        if (sig.isPresent()) { ext = sig.get().score(); drivers.add("external signal " + ext + " from " + sig.get().source()); } else drivers.add("no external signal (left out)");
        long wsum = (perf == null ? 0 : wp) + (src == null ? 0 : ws) + (ext == null ? 0 : we);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("vendor", vendor); out.put("performanceRisk", perf); out.put("sourcingRisk", src); out.put("externalRisk", ext); out.put("provider", prov.id()); out.put("drivers", drivers);
        if (wsum == 0) { out.put("score", null); out.put("tier", "UNKNOWN"); } else {
            long score = ((perf == null ? 0 : wp * perf) + (src == null ? 0 : ws * src) + (ext == null ? 0 : we * ext) + wsum / 2) / wsum;
            out.put("score", score);
            out.put("tier", score >= config.number(MmMaterialsConfigKeys.RISK_HIGH, null) ? "HIGH" : score >= config.number(MmMaterialsConfigKeys.RISK_MED, null) ? "MEDIUM" : "LOW");
        }
        long exposure = 0;
        for (ProcurementFacts.OrderLine l : procurement.orderLines(null, null)) if (vendor.equals(l.vendor()) && l.receivedMilli() < l.qtyMilli()) exposure += l.value() * (l.qtyMilli() - l.receivedMilli()) / Math.max(1, l.qtyMilli());
        out.put("openOrderValue", exposure);
        return out;
    }

    /** Every vendor with a standing, an external signal or open orders; highest score first (unknown last). */
    public List<Map<String, Object>> overview() {
        TreeSet<String> vendors = new TreeSet<>();
        standings.all().forEach(s -> vendors.add(s.vendor()));
        for (ProcurementFacts.OrderLine l : procurement.orderLines(null, null)) vendors.add(l.vendor());
        List<Map<String, Object>> out = new ArrayList<>();
        for (String v : vendors) out.add(score(v));
        out.sort(Comparator.comparingLong((Map<String, Object> m) -> m.get("score") == null ? Long.MAX_VALUE : -(Long) m.get("score")).thenComparing(m -> String.valueOf(m.get("vendor"))));
        return out;
    }
}
