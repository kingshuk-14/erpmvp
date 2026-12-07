package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.src.api.SupplierStanding;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/** Publishes the current scorecard and risk snapshot of {@link SupplierPerformanceService} through the sourcing API (no recomputation, no duplicate of the scorecard). */
@Service
public class SupplierStandingService implements SupplierStanding {
    private final SrcCore core;
    private final SupplierPerformanceService performance;

    public SupplierStandingService(SrcCore core, SupplierPerformanceService performance) { this.core = core; this.performance = performance; }

    @SuppressWarnings("unchecked")
    private static List<String> strings(Object o) { return o instanceof List<?> l ? new ArrayList<>((List<String>) l) : List.of(); }

    @Override
    public Optional<Standing> of(String vendor) {
        Optional<Doc> s = performance.latestScorecard(vendor), r = performance.latestRisk(vendor);
        if (s.isEmpty() && r.isEmpty()) return Optional.empty();
        Doc sc = s.orElse(null), rk = r.orElse(null);
        return Optional.of(new Standing(vendor, sc == null ? null : Data.str(sc.data(), "tier"), sc == null ? null : Data.lng(sc.data(), "overall"),
                sc == null || sc.data().get("otifBp") == null ? null : Data.lng(sc.data(), "otifBp"), sc == null || sc.data().get("qualityBp") == null ? null : Data.lng(sc.data(), "qualityBp"),
                sc == null || sc.data().get("responseBp") == null ? null : Data.lng(sc.data(), "responseBp"), sc == null ? List.of() : strings(sc.data().get("flags")), sc == null ? null : Data.str(sc.data(), "to"),
                rk == null ? null : Data.str(rk.data(), "tier"), rk == null ? null : Data.lng(rk.data(), "score"), rk == null ? List.of() : strings(rk.data().get("notes")), rk == null ? null : Data.str(rk.data(), "asOf")));
    }

    @Override
    public List<Standing> all() {
        TreeSet<String> vendors = new TreeSet<>();
        for (Doc d : core.all(com.alphaxine.alphavyne.src.api.SrcDocTypes.SCORECARD, "CURRENT")) vendors.add(Data.str(d.data(), "vendor"));
        for (Doc d : core.all(com.alphaxine.alphavyne.src.api.SrcDocTypes.RISKSNAP, "CURRENT")) vendors.add(Data.str(d.data(), "vendor"));
        List<Standing> out = new ArrayList<>();
        for (String v : vendors) of(v).ifPresent(out::add);
        return out;
    }
}
