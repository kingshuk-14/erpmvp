package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.mm.api.ProjectCommitmentApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.internal.config.PsA1Config;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Availability control (PS-014, SAP OPS9/CJBN) and commitments (PS-015). With {@code ps.avc.enabled} on and an availability control profile on the project, a booking is judged against the budget of its element
 * (or the released budget, if the profile says so): usage at or above the profile's warning threshold is a WARN (the booking is posted and the warning is kept on it), usage above the error threshold is an
 * ERROR (the booking is held as BLOCKED, as the binary rule does). Open purchase order commitments count as used budget when the profile says so. Thresholds are basis points of the limit and are configuration data, never constants.
 */
@Component
public class AvailabilityControl {
    public record Decision(String level, String message, long limit, long used, long usedBp, long commitments) {}

    private final RecordStores stores;
    private final ConfigApi config;
    private final ProjectCommitmentApi commitments;

    public AvailabilityControl(RecordStores stores, ConfigApi config, ProjectCommitmentApi commitments) { this.stores = stores; this.config = config; this.commitments = commitments; }

    private RecordStore store() { return stores.of("ps"); }

    public boolean commitmentsOn() { return config.bool(PsA1Config.COMMITMENTS_ENABLED, null); }

    /** Open commitments of the project by WBS element ("" = charged to the project as a whole). */
    public Map<String, Long> commitmentsByWbs(String project) {
        Map<String, Long> out = new java.util.LinkedHashMap<>();
        for (ProjectCommitmentApi.Commitment c : commitments.openFor(project)) out.merge(c.wbs() == null ? "" : c.wbs(), c.openValue(), Long::sum);
        return out;
    }

    public List<ProjectCommitmentApi.Commitment> commitmentLines(String project) { return commitments.openFor(project); }

    /** Judges a booking of {@code amount} on the leaf {@code el}, with {@code actualBefore} already booked on it; null when availability control does not apply (off, or no profile). */
    public Decision check(Doc prj, Map<String, Object> el, long actualBefore, long amount) {
        if (!config.bool(PsA1Config.AVC_ENABLED, null)) return null;
        String code = Data.str(prj.data(), "avcProfile");
        if (code == null) return null;
        Doc p = store().find("ref." + PsA1Types.AVC_PROFILE, code).filter(x -> "ACTIVE".equals(x.status())).orElse(null);
        if (p == null) return null;
        long budget = el.get("budget") == null ? 0 : Data.lng(el, "budget");
        long limit = Data.bool(p.data(), "useReleasedBudget") && el.get("released") != null ? Math.min(budget, Data.lng(el, "released")) : budget;
        long commit = Data.bool(p.data(), "includeCommitments") ? commitmentsByWbs(prj.number()).getOrDefault(Data.str(el, "wbs"), 0L) : 0L;
        long used = actualBefore + commit + amount;
        long errorAt = Data.lng(p.data(), "errorAtBp"), warnAt = p.data().get("warnAtBp") == null ? 0 : Data.lng(p.data(), "warnAtBp");
        long usedBp = limit <= 0 ? (used > 0 ? Long.MAX_VALUE : 0) : BigDecimal.valueOf(used).multiply(BigDecimal.valueOf(10000)).divide(BigDecimal.valueOf(limit), 0, RoundingMode.HALF_UP).longValue();
        String where = "WBS element " + Data.str(el, "wbs") + ": " + (commit > 0 ? "booked " + (actualBefore + amount) + " plus commitments " + commit : "booked " + (actualBefore + amount)) + " against " + limit;
        if (usedBp > errorAt) return new Decision("ERROR", where + " exceeds the error threshold of profile " + code + " (" + errorAt + " bp).", limit, used, usedBp, commit);
        if (warnAt > 0 && usedBp >= warnAt) return new Decision("WARN", where + " reaches the warning threshold of profile " + code + " (" + warnAt + " bp).", limit, used, usedBp, commit);
        return new Decision("OK", "", limit, used, usedBp, commit);
    }
}
