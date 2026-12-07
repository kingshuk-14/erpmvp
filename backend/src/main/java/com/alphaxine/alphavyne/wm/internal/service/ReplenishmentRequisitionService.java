package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns the REORDER suggestions of the demand-driven replenishment (WM-005) into ONE draft purchase requisition, created through the document engine as the signed-in user (Materials
 * Management owns requisitions; the document kind is addressed generically so WM does not depend on MM). Quantities already held by an open requisition this service created for the
 * warehouse are not requested again. Nothing is approved or ordered here: a buyer takes over in MM.
 */
@Service
public class ReplenishmentRequisitionService {
    static final String NOTE = "Warehouse replenishment";
    private final InventoryInsightService insight;
    private final DocEngine engine;
    private final OrgDirectory org;
    private final MasterDataDirectory master;
    private final Clock clock;

    public ReplenishmentRequisitionService(InventoryInsightService insight, DocEngine engine, OrgDirectory org, MasterDataDirectory master, Clock clock) {
        this.insight = insight; this.engine = engine; this.org = org; this.master = master; this.clock = clock;
    }

    private Map<String, Long> requested(String plant, String sloc, Principal by) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (Doc pr : engine.list("mm", "PR", RecordStore.Query.of("PR").limit(100000), by)) {
            if (!plant.equals(Data.str(pr.data(), "plant")) || !List.of("DRAFT", "APPROVED").contains(pr.status()) || !String.valueOf(Data.str(pr.data(), "note")).equals(NOTE + " " + plant + "/" + sloc)) continue;
            for (Map<String, Object> l : Data.lines(pr.data())) out.merge(Data.str(l, "material"), Qty.milli(l.get("qty")), Long::sum);
        }
        return out;
    }

    /** What would be requested: each REORDER suggestion less what open warehouse requisitions already hold. */
    public List<Map<String, Object>> preview(String plant, String sloc, Principal by) {
        Map<String, Long> held = requested(plant, sloc, by);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (InventoryInsightService.Suggestion s : insight.replenishment(plant, sloc).suggestions()) {
            if (!"REORDER".equals(s.kind())) continue;
            long already = held.getOrDefault(s.material(), 0L), toRequest = Math.max(0, s.suggestedQtyMilli() - already);
            rows.add(Data.mapOf("material", s.material(), "positionMilli", s.positionMilli(), "suggestedMilli", s.suggestedQtyMilli(), "alreadyRequestedMilli", already, "toRequestMilli", toRequest, "rationale", s.rationale()));
        }
        return rows;
    }

    @Transactional
    public Doc create(String plant, String sloc, String companyCode, Principal by) {
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> r : preview(plant, sloc, by)) {
            if (Data.lng(r, "toRequestMilli") <= 0) continue;
            lines.add(Data.mapOf("material", r.get("material"), "qty", Qty.of(Data.lng(r, "toRequestMilli")), "uom", master.materialBaseUom(String.valueOf(r.get("material"))).orElse("EA"), "requiredDate", LocalDate.now(clock).toString()));
        }
        if (lines.isEmpty()) throw new PlatformException.Invalid("Nothing needs to be requested for " + plant + "/" + sloc + " (no material at its reorder point, or it is already requested).");
        String cur = org.companyCurrency(companyCode).orElseThrow(() -> new PlatformException.Invalid("Company " + companyCode + " has no currency."));
        Map<String, Object> h = Data.mapOf("companyCode", companyCode, "plant", plant, "docDate", LocalDate.now(clock).toString(), "currency", cur, "requester", by.username(), "note", NOTE + " " + plant + "/" + sloc);
        return engine.create("mm", "PR", h, lines, by);
    }
}
