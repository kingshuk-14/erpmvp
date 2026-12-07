package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Stage-gate approval workflow (PS-010). Gates are reference data (sequence, criteria, what stays blocked); a review document per project and gate carries the criteria as lines and
 * is passed through the approval chain configured for it. Gates are passed in sequence; a gate that blocks cost or billing keeps cost bookings or project invoices refused until it is passed.
 */
@Service
public class StageGateService {
    private final RecordStores stores;

    public StageGateService(RecordStores stores) { this.stores = stores; }

    private RecordStore store() { return stores.of("ps"); }

    private static String ref() { return "ref." + PsDocTypes.STAGE_GATE; }

    static List<Doc> gates(RecordStore st) {
        List<Doc> g = new ArrayList<>(st.list(RecordStore.Query.of(ref()).status("ACTIVE").limit(1000)));
        g.sort(Comparator.comparingLong((Doc d) -> Data.lng(d.data(), "sequence")).thenComparing(Doc::number));
        return g;
    }

    private static boolean passed(RecordStore st, String project, String gate) {
        for (Doc r : st.list(RecordStore.Query.of(PsDocTypes.GATEREVIEW).data("project", project).limit(10000))) if (gate.equals(Data.str(r.data(), "gate")) && "PASSED".equals(r.status())) return true;
        return false;
    }

    /** Codes of the gates with the flag ("blocksCost" or "blocksBilling") that the project has not passed yet. */
    static List<String> unmet(RecordStore st, String project, String flag) {
        List<String> out = new ArrayList<>();
        for (Doc g : gates(st)) if (Data.bool(g.data(), flag) && !passed(st, project, g.number())) out.add(g.number());
        return out;
    }

    public Doc beforeSave(Doc d, boolean creating) {
        Doc prj = store().find(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElseThrow(() -> new PlatformException.Invalid("Project not found."));
        Doc gate = store().find(ref(), Data.str(d.data(), "gate")).filter(g -> !"INACTIVE".equals(g.status())).orElseThrow(() -> new PlatformException.Invalid("Stage gate " + Data.str(d.data(), "gate") + " not found or switched off."));
        if (!creating) return d;
        List<String> errors = new ArrayList<>();
        if (passed(store(), prj.number(), gate.number())) errors.add("Gate " + gate.number() + " is already passed for project " + prj.number() + ".");
        for (Doc r : store().list(RecordStore.Query.of(PsDocTypes.GATEREVIEW).data("project", prj.number()).limit(10000)))
            if (gate.number().equals(Data.str(r.data(), "gate")) && ("OPEN".equals(r.status()) || "IN_APPROVAL".equals(r.status()))) errors.add("Gate " + gate.number() + " already has an open review (" + r.number() + ").");
        for (Doc g : gates(store())) {
            if (Data.lng(g.data(), "sequence") >= Data.lng(gate.data(), "sequence")) break;
            if (!passed(store(), prj.number(), g.number())) errors.add("Gate " + g.number() + " (" + Data.str(g.data(), "name") + ") must be passed before " + gate.number() + ".");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        List<Map<String, Object>> lines = Data.lines(d.data());
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (lines.isEmpty() && Data.str(gate.data(), "criteria") != null) {
            for (String c : Data.str(gate.data(), "criteria").split("\\R")) if (!c.isBlank()) lines.add(Data.mapOf("criterion", c.trim(), "met", "NO"));
            m.put("lines", lines);
        }
        m.put("gateSequence", Data.lng(gate.data(), "sequence")); m.put("gateName", Data.str(gate.data(), "name"));
        return d.withData(m);
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> p, String by) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if ("pass".equals(action)) {
            List<String> open = new ArrayList<>();
            for (Map<String, Object> l : Data.lines(d.data())) if (!"YES".equals(Data.str(l, "met"))) open.add(Data.str(l, "criterion"));
            if (!open.isEmpty()) throw new PlatformException.Invalid("Criteria not met: " + String.join("; ", open) + ".");
            m.put("passedBy", by);
        } else { m.put("failedBy", by); m.put("failReason", Data.str(p, "reason")); }
        return d.withData(m);
    }

    /** Every configured gate with the project's state against it. */
    public Map<String, Object> status(String project) {
        store().find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.NotFound("Project " + project + " does not exist."));
        List<Map<String, Object>> rows = new ArrayList<>();
        boolean previousPassed = true;
        for (Doc g : gates(store())) {
            String state = "NOT_STARTED", review = null;
            for (Doc r : store().list(RecordStore.Query.of(PsDocTypes.GATEREVIEW).data("project", project).limit(10000))) {
                if (!g.number().equals(Data.str(r.data(), "gate"))) continue;
                boolean open = "OPEN".equals(r.status()) || "IN_APPROVAL".equals(r.status());
                if ("PASSED".equals(r.status()) || (open && !"PASSED".equals(state)) || ("FAILED".equals(r.status()) && "NOT_STARTED".equals(state))) { state = r.status(); review = r.number(); }
            }
            rows.add(Data.mapOf("gate", g.number(), "name", Data.str(g.data(), "name"), "sequence", Data.lng(g.data(), "sequence"), "state", state, "review", review, "blocksCost", Data.bool(g.data(), "blocksCost"), "blocksBilling", Data.bool(g.data(), "blocksBilling"), "canStart", previousPassed && !"PASSED".equals(state)));
            previousPassed = "PASSED".equals(state);
        }
        return Data.mapOf("project", project, "gates", rows);
    }
}
