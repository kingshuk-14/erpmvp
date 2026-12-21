package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsA1Config;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Completion checks before a project is closed (PS-035, SAP CJ20N TECO/CLSD pre-checks). Each check says what is open and whether it blocks (BLOCK) or only warns (WARN): open purchase commitments,
 * achieved milestones not invoiced, held (BLOCKED) cost bookings, change orders and budget documents in draft, open gate reviews, unbilled plan milestones and retention not yet released, elements that are
 * not closed. With {@code ps.close.enforce_checks} on, closing is refused while a BLOCK item is open; a person with {@code ps.project.close_override} may close anyway with a reason, which is kept on the project.
 */
@Service
public class CloseChecks {
    private final RecordStores stores;
    private final ConfigApi config;
    private final AvailabilityControl avc;
    private final Clock clock;

    private final java.util.function.Supplier<UnsettledCost> settlement;

    public CloseChecks(RecordStores stores, ConfigApi config, AvailabilityControl avc, Clock clock) { this(stores, config, avc, clock, (java.util.function.Supplier<UnsettledCost>) null); }

    public CloseChecks(RecordStores stores, ConfigApi config, AvailabilityControl avc, Clock clock, java.util.function.Supplier<UnsettledCost> settlement) { this.stores = stores; this.config = config; this.avc = avc; this.clock = clock; this.settlement = settlement; }

    @org.springframework.beans.factory.annotation.Autowired
    public CloseChecks(RecordStores stores, ConfigApi config, AvailabilityControl avc, Clock clock, @org.springframework.context.annotation.Lazy UnsettledCost settlement) { this(stores, config, avc, clock, (java.util.function.Supplier<UnsettledCost>) (() -> settlement)); }

    private RecordStore store() { return stores.of("ps"); }

    private static Map<String, Object> item(String code, String severity, long count, long amount, String message) {
        return Data.mapOf("code", code, "severity", severity, "count", count, "amount", amount, "message", message);
    }

    private List<Doc> docs(String kind, String project, String... statuses) {
        List<Doc> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of(kind).data("project", project).limit(20000))) if (statuses.length == 0 || java.util.Arrays.asList(statuses).contains(d.status())) out.add(d);
        return out;
    }

    /** All open items of the project (empty list: nothing stands in the way). Read only. */
    public List<Map<String, Object>> run(Doc prj) {
        String p = prj.number();
        List<Map<String, Object>> out = new ArrayList<>();
        long open = avc.commitmentLines(p).stream().mapToLong(c -> c.openValue()).sum(), openN = avc.commitmentLines(p).size();
        if (openN > 0) out.add(item("OPEN_COMMITMENTS", "BLOCK", openN, open, openN + " purchase order line(s) charged to this project are not received yet."));
        long unbilled = 0, unbilledN = 0, future = 0, futureN = 0, retention = 0;
        for (Doc plan : docs(PsDocTypes.BILLPLAN, p, "ACTIVE")) {
            for (Map<String, Object> l : Data.lines(plan.data())) {
                if (Boolean.TRUE.equals(l.get("billed"))) continue;
                if (Boolean.TRUE.equals(l.get("achieved"))) { unbilledN++; unbilled += Data.lng(l, "gross"); } else { futureN++; future += Data.lng(l, "gross"); }
            }
            retention += Data.lng(plan.data(), "retentionHeld") - Data.lng(plan.data(), "retentionReleased");
        }
        if (unbilledN > 0) out.add(item("UNBILLED_WIP", "BLOCK", unbilledN, unbilled, unbilledN + " achieved milestone(s) are not invoiced (unbilled work in progress)."));
        if (futureN > 0) out.add(item("MILESTONES_NOT_ACHIEVED", "WARN", futureN, future, futureN + " billing milestone(s) are not achieved; the contract value is not fully invoiced."));
        if (retention > 0) out.add(item("RETENTION_HELD", "WARN", 1, retention, "Retention is still held and not released."));
        UnsettledCost settle = settlement == null ? null : settlement.get();
        if (settle != null && config.bool(com.alphaxine.alphavyne.ps.api.PsW3.CFG_SETTLE_BEFORE_CLOSE, prj.companyCode())) {   // PS-034
            long un = settle.unsettled(prj, null);
            if (un != 0) out.add(item("UNSETTLED_COST", "BLOCK", 1, un, "Project cost of " + un + " (minor units) is not settled to its receivers."));
        }
        List<Doc> blocked = docs(PsDocTypes.COST, p, "BLOCKED");
        if (!blocked.isEmpty()) out.add(item("BLOCKED_BOOKINGS", "BLOCK", blocked.size(), blocked.stream().mapToLong(Doc::amount).sum(), blocked.size() + " cost booking(s) wait for an overrun decision."));
        List<Doc> cos = docs(PsDocTypes.CHANGE, p, "DRAFT", "IN_APPROVAL");
        if (!cos.isEmpty()) out.add(item("OPEN_CHANGE_ORDERS", "BLOCK", cos.size(), 0, cos.size() + " change order(s) are not decided."));
        List<Doc> bds = docs(PsA1Types.BUDGET, p, "DRAFT", "IN_APPROVAL");
        if (!bds.isEmpty()) out.add(item("OPEN_BUDGET_DOCUMENTS", "WARN", bds.size(), bds.stream().mapToLong(Doc::amount).sum(), bds.size() + " budget document(s) are not applied."));
        List<Doc> gr = docs(PsDocTypes.GATEREVIEW, p, "OPEN", "IN_APPROVAL");
        if (!gr.isEmpty()) out.add(item("OPEN_GATE_REVIEWS", "WARN", gr.size(), 0, gr.size() + " stage-gate review(s) are open."));
        if (config.bool(PsA1Config.STATUS_CONTROL, null)) {
            long notClosed = Data.lines(prj.data()).stream().filter(l -> !"CLSD".equals(StructureRules.statusOf(prj, l))).count();
            if (notClosed > 0) out.add(item("ELEMENTS_NOT_CLOSED", "WARN", notClosed, 0, notClosed + " WBS element(s) are not closed; closing the project closes them."));
        }
        return out;
    }

    public Map<String, Object> report(Doc prj) {
        List<Map<String, Object>> items = run(prj);
        long blockers = items.stream().filter(i -> "BLOCK".equals(i.get("severity"))).count();
        return Data.mapOf("project", prj.number(), "status", prj.status(), "enforced", config.bool(PsA1Config.CLOSE_ENFORCE, null), "items", items, "blockers", blockers, "warnings", (long) items.size() - blockers, "canClose", blockers == 0);
    }

    /** Called when the close action runs. Off: nothing. On: refuses while a blocker is open unless overridden; the result is kept on the project. */
    public Map<String, Object> enforce(Doc prj, Map<String, Object> params, Principal by) {
        Map<String, Object> m = new LinkedHashMap<>(prj.data());
        if (!config.bool(PsA1Config.CLOSE_ENFORCE, null)) return m;
        List<Map<String, Object>> items = run(prj);
        List<Map<String, Object>> blockers = items.stream().filter(i -> "BLOCK".equals(i.get("severity"))).toList();
        String reason = Data.str(params, "overrideReason");
        Map<String, Object> snap = Data.mapOf("on", LocalDate.now(clock).toString(), "by", by.username(), "items", items);
        if (!blockers.isEmpty()) {
            if (reason == null) throw new PlatformException.Invalid(blockers.stream().map(i -> String.valueOf(i.get("message"))).toList().stream().map(x -> "Cannot close: " + x).toList());
            if (!by.has(PsA1Types.P_CLOSE_OVERRIDE)) throw new PlatformException.Forbidden("Closing with open items needs the permission " + PsA1Types.P_CLOSE_OVERRIDE + ".");
            snap.put("overrideReason", reason);
            snap.put("overridden", blockers.stream().map(i -> i.get("code")).toList());
        }
        m.put("closeChecks", snap);
        return m;
    }
}
