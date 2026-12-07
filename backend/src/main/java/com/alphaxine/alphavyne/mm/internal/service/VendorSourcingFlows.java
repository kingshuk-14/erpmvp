package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmMaterialsConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SupplierStanding;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * From an approved purchase requisition to an e-sourcing event (MM-003): the lines of the requisition become the lines of a draft RFQ and the best-ranked vendors that meet
 * the vendor evaluation thresholds are invited. The event then runs in sourcing (bids, reverse auction, award) and the order comes from the award as before.
 */
@Service
public class VendorSourcingFlows {
    public record Request(String requisition, String title, String deadline, Long maxInvitees, List<String> vendors) {}

    private final DocEngine engine;
    private final SupplierStanding standings;
    private final VendorEvaluationService evaluation;
    private final ConfigApi config;
    private final Clock clock;

    public VendorSourcingFlows(DocEngine engine, SupplierStanding standings, VendorEvaluationService evaluation, ConfigApi config, Clock clock) {
        this.engine = engine; this.standings = standings; this.evaluation = evaluation; this.config = config; this.clock = clock;
    }

    @Transactional
    public Map<String, Object> sourceRequisition(Request in, Principal by) {
        Doc pr = engine.get("mm", MmDocTypes.PR, in.requisition(), by);
        if (!"APPROVED".equals(pr.status())) throw new PlatformException.Conflict("Requisition " + pr.number() + " is " + pr.status() + "; only an approved requisition can be sent to sourcing.");
        LocalDate today = LocalDate.now(clock);
        long days = config.number(MmMaterialsConfigKeys.DEADLINE_DAYS, null);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(pr.data())) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("material", l.get("material")); o.put("qty", l.get("qty")); o.put("uom", l.get("uom"));
            if (l.get("requiredDate") != null) o.put("targetDate", l.get("requiredDate"));
            lines.add(o);
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", pr.companyCode()); h.put("plant", Data.str(pr.data(), "plant")); h.put("title", in.title() == null || in.title().isBlank() ? "Sourcing for " + pr.number() : in.title().trim());
        h.put("rfxType", "RFQ"); h.put("currency", pr.currency()); h.put("docDate", today.toString()); h.put("deadline", in.deadline() == null || in.deadline().isBlank() ? today.plusDays(days).toString() : in.deadline());
        h.put("description", "Created from requisition " + pr.number());
        Doc rfq = engine.create("src", SrcDocTypes.RFQ, h, lines, by);
        List<String> candidates = new ArrayList<>();
        if (in.vendors() != null && !in.vendors().isEmpty()) candidates.addAll(in.vendors());
        else standings.all().stream().sorted(Comparator.comparing((SupplierStanding.Standing s) -> s.scorecardOverall() == null ? Long.MIN_VALUE : -s.scorecardOverall()).thenComparing(SupplierStanding.Standing::vendor)).forEach(s -> candidates.add(s.vendor()));
        long max = in.maxInvitees() != null ? in.maxInvitees() : config.number(MmMaterialsConfigKeys.INVITE_MAX, null);
        List<String> invited = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        for (String v : candidates) {
            if (invited.size() >= max) break;
            List<String> short_ = evaluation.shortfalls(v);
            if (!short_.isEmpty()) { skipped.add(Map.of("vendor", v, "reasons", short_)); continue; }
            engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", v), by);
            invited.add(v);
        }
        engine.follow(pr, "SRC_RFQ", rfq.number(), pr.companyCode(), by.username());
        return Data.mapOf("event", rfq.number(), "invited", invited, "skipped", skipped);
    }
}
