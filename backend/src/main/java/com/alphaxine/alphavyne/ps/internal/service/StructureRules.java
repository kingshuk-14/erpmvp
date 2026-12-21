package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Project structure rules of Wave A1: the project profile (PS-001), WBS element attributes and indicators (PS-003) and the element status model (PS-004: CRTD, REL, TECO, CLSD, LKD plus configurable user statuses).
 * The status of an element that carries none is derived from the project (ACTIVE: REL, PLANNED: CRTD, CLOSED or CANCELLED: CLSD), so switching the status control on later is deterministic. A booking is judged by the
 * most restrictive status on the element and its parents.
 */
@Service
public class StructureRules {
    static final Map<String, Map<String, String>> MOVES = Map.of(
            "release", Map.of("CRTD", "REL"), "teco", Map.of("REL", "TECO"), "reopen", Map.of("TECO", "REL"), "close", Map.of("TECO", "CLSD"), "lock", Map.of("CRTD", "LKD", "REL", "LKD"));
    private final RecordStores stores;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private final ProjectAccess access;
    private final AvailabilityControl avc;

    public StructureRules(RecordStores stores, ConfigApi config, AuditLog audit, Clock clock, ProjectAccess access, AvailabilityControl avc) {
        this.stores = stores; this.config = config; this.audit = audit; this.clock = clock; this.access = access; this.avc = avc;
    }

    private RecordStore store() { return stores.of("ps"); }

    public void requireWrite(Doc prj, Principal by) { if (prj != null) access.requireWrite(prj, by); }

    public boolean statusControl() { return config.bool(PsA1Config.STATUS_CONTROL, null); }

    /** The status of an element; derived from the project when the element has none. */
    public static String statusOf(Doc prj, Map<String, Object> line) {
        String s = Data.str(line, "status");
        if (s != null) return s;
        return switch (prj.status()) { case "ACTIVE" -> "REL"; case "PLANNED" -> "CRTD"; default -> "CLSD"; };
    }

    private static Map<String, Map<String, Object>> byCode(Doc prj) {
        Map<String, Map<String, Object>> m = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(prj.data())) m.put(Data.str(l, "wbs"), l);
        return m;
    }

    // ---- save-time rules (PS-001, PS-003) ----------------------------------------------------------------------------------

    /** Applies profile defaults to the header, validates the element attributes and normalises the element status of a project that is not released yet. Adds errors; returns header values to merge. */
    public Map<String, Object> beforeSave(Doc d, List<Map<String, Object>> lines, List<String> errors) {
        Map<String, Object> header = new LinkedHashMap<>();
        Doc profile = null;
        String code = Data.str(d.data(), "profile");
        if (code != null) profile = store().find("ref." + PsA1Types.PROFILE, code).filter(p -> "ACTIVE".equals(p.status())).orElse(null);
        if (code != null && profile == null) errors.add("Project profile " + code + " does not exist or is switched off.");
        if (profile != null) for (String k : new String[] {"projectType", "profitCentre", "avcProfile"}) if (Data.str(d.data(), k) == null && Data.str(profile.data(), k) != null) header.put(k, Data.str(profile.data(), k));
        boolean needResp = profile != null && Data.bool(profile.data(), "requireElementResponsible"), billingDefault = profile != null && Data.bool(profile.data(), "billingElementDefault");
        boolean control = statusControl();
        for (Map<String, Object> l : lines) {
            boolean leaf = Data.bool(l, "leaf");
            String w = Data.str(l, "wbs");
            if (l.get("acctAssign") instanceof Boolean b && b && !leaf) errors.add("WBS element " + w + " has children and cannot be an account assignment element: cost is booked on leaf elements.");
            if (l.get("billingElement") instanceof Boolean b && b && !leaf) errors.add("WBS element " + w + " has children and cannot be a billing element: milestones link to leaf elements.");
            if (needResp && leaf && Data.str(l, "responsible") == null) errors.add("WBS element " + w + " needs a responsible person (project profile " + code + ").");
            if (l.get("billingElement") == null && leaf && billingDefault) l.put("billingElement", true);
            if (Data.str(l, "userStatus") != null && store().find("ref." + PsA1Types.WBS_USER_STATUS, Data.str(l, "userStatus")).isEmpty()) errors.add("WBS element " + w + ": user status " + Data.str(l, "userStatus") + " does not exist.");
            if ("PLANNED".equals(d.status()) || d.id() == 0) { if (control) l.put("status", "CRTD"); else l.remove("status"); }
        }
        return header;
    }

    // ---- booking rules -------------------------------------------------------------------------------------------------------

    /** Reasons a cost booking on this leaf element is refused by status, user status or indicator rules; empty when it may be booked (or the controls are off). */
    public List<String> costBlockers(Doc prj, Map<String, Object> el) {
        List<String> out = new ArrayList<>();
        Map<String, Map<String, Object>> codes = byCode(prj);
        String w = Data.str(el, "wbs");
        if (statusControl()) {
            int guard = 0;
            for (Map<String, Object> c = el; c != null && guard++ < 100; c = codes.get(Data.str(c, "parent"))) {
                String st = statusOf(prj, c);
                if (!"REL".equals(st)) { out.add("WBS element " + Data.str(c, "wbs") + (c == el ? "" : " (above " + w + ")") + " has status " + st + "; cost can be booked only on released (REL) elements."); break; }
            }
            String us = Data.str(el, "userStatus");
            if (us != null) {
                Doc u = store().find("ref." + PsA1Types.WBS_USER_STATUS, us).orElse(null);
                if (u != null && "ACTIVE".equals(u.status()) && !Data.bool(u.data(), "allowsCost")) out.add("WBS element " + w + " has user status " + us + " (" + Data.str(u.data(), "name") + "), which does not allow cost.");
            }
        }
        if (config.bool(PsA1Config.ENFORCE_INDICATORS, null) && Boolean.FALSE.equals(el.get("acctAssign"))) out.add("WBS element " + w + " is not marked as an account assignment element.");
        return out;
    }

    /** Reasons a milestone cannot be linked to or invoiced for this element. */
    public List<String> billingBlockers(Doc prj, String wbs) {
        List<String> out = new ArrayList<>();
        Map<String, Object> el = byCode(prj).get(wbs);
        if (el == null) return out;
        if (config.bool(PsA1Config.ENFORCE_INDICATORS, null) && !Boolean.TRUE.equals(el.get("billingElement"))) out.add("WBS element " + wbs + " is not marked as a billing element.");
        String us = Data.str(el, "userStatus");
        if (statusControl() && us != null) {
            Doc u = store().find("ref." + PsA1Types.WBS_USER_STATUS, us).orElse(null);
            if (u != null && "ACTIVE".equals(u.status()) && !Data.bool(u.data(), "allowsBilling")) out.add("WBS element " + wbs + " has user status " + us + ", which does not allow billing.");
        }
        return out;
    }

    /** Release of the project: with the status control on and the key set, every element is released with it. */
    public Map<String, Object> onRelease(Doc prj) {
        Map<String, Object> m = new LinkedHashMap<>(prj.data());
        if (!statusControl()) return m;
        List<Map<String, Object>> lines = Data.lines(prj.data());
        boolean all = config.bool(PsA1Config.RELEASE_WITH_PROJECT, null);
        for (Map<String, Object> l : lines) {
            if (all || Data.str(l, "parent") == null) l.put("status", "REL"); else l.put("status", "CRTD");   // otherwise only the top elements are released with the project
        }
        m.put("lines", lines);
        return m;
    }

    /** Closing the project closes every element (status control on). */
    public Map<String, Object> onClose(Doc prj) {
        Map<String, Object> m = new LinkedHashMap<>(prj.data());
        if (!statusControl()) return m;
        List<Map<String, Object>> lines = Data.lines(prj.data());
        for (Map<String, Object> l : lines) l.put("status", "CLSD");
        m.put("lines", lines);
        return m;
    }

    // ---- element status change (PS-004) -----------------------------------------------------------------------------------------

    private static List<String> branch(Doc prj, String root) {
        List<String> out = new ArrayList<>(List.of(root));
        boolean grew = true;
        List<Map<String, Object>> lines = Data.lines(prj.data());
        while (grew) { grew = false; for (Map<String, Object> l : lines) if (out.contains(Data.str(l, "parent")) && !out.contains(Data.str(l, "wbs"))) { out.add(Data.str(l, "wbs")); grew = true; } }
        return out;
    }

    /**
     * Release, technically complete (teco), reopen, close, lock or unlock one element, or with {@code cascade} the element and everything below it. Elements for which the move is not allowed from their
     * status are skipped and reported; an element-level request that is not allowed is refused. Needs an ACTIVE project and {@code ps.wbs.status_control} on.
     */
    public Map<String, Object> setStatus(String project, String wbs, String action, boolean cascade, String reason, Principal by) {
        if (!statusControl()) throw new PlatformException.Conflict("Element status control is switched off (configuration " + PsA1Config.STATUS_CONTROL + ").");
        if (!MOVES.containsKey(action) && !"unlock".equals(action)) throw new PlatformException.Invalid("Unknown status action '" + action + "' (release, teco, reopen, close, lock, unlock).");
        Doc prj = store().findForUpdate(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.NotFound("Project " + project + " does not exist."));
        access.requireWrite(prj, by);
        if (!"ACTIVE".equals(prj.status())) throw new PlatformException.Conflict("Project " + project + " is " + prj.status() + "; element status can be changed on a released project.");
        Map<String, Map<String, Object>> codes = byCode(prj);
        if (!codes.containsKey(wbs)) throw new PlatformException.NotFound("WBS element " + wbs + " is not in project " + project + ".");
        List<String> targets = cascade ? branch(prj, wbs) : List.of(wbs);
        List<String> changed = new ArrayList<>();
        List<Object> skipped = new ArrayList<>(), history = prj.data().get("statusHistory") instanceof List<?> h ? new ArrayList<>((List<Object>) (List<?>) h) : new ArrayList<>();
        String today = java.time.LocalDate.now(clock).toString();
        for (String t : targets) {
            Map<String, Object> l = codes.get(t);
            String from = statusOf(prj, l), to;
            if ("unlock".equals(action)) to = "LKD".equals(from) ? (Data.str(l, "statusBeforeLock") == null ? "REL" : Data.str(l, "statusBeforeLock")) : null;
            else to = MOVES.get(action).get(from);
            if (to == null) { skipped.add(Data.mapOf("wbs", t, "status", from, "reason", "'" + action + "' is not allowed from " + from + ".")); continue; }
            if ("release".equals(action) && Data.str(l, "parent") != null && !cascade) {
                String ps = statusOf(prj, codes.get(Data.str(l, "parent")));
                if ("CRTD".equals(ps)) { skipped.add(Data.mapOf("wbs", t, "status", from, "reason", "Release the parent element " + Data.str(l, "parent") + " first.")); continue; }
            }
            if ("close".equals(action) && avc.commitmentsOn()) {
                long open = avc.commitmentsByWbs(project).getOrDefault(t, 0L);
                if (open > 0) { skipped.add(Data.mapOf("wbs", t, "status", from, "reason", "Open purchase order commitments of " + open + " are charged to this element.")); continue; }
            }
            if ("lock".equals(action)) l.put("statusBeforeLock", from);
            l.put("status", to);
            changed.add(t);
            history.add(Data.mapOf("on", today, "by", by.username(), "wbs", t, "from", from, "to", to, "action", action, "reason", reason == null ? "" : reason));
        }
        if (!cascade && changed.isEmpty()) throw new PlatformException.Conflict(String.valueOf(((Map<?, ?>) skipped.get(0)).get("reason")));
        if (!changed.isEmpty()) {
            Map<String, Object> m = new LinkedHashMap<>(prj.data());
            m.put("lines", new ArrayList<>(codes.values()));
            m.put("statusHistory", history);
            if (!store().update(prj.withData(m))) throw new PlatformException.Conflict("The project was changed by someone else; reload and retry.");
            audit.record(AuditEvent.of(by.username(), "ps", "WBS_STATUS_" + action.toUpperCase(java.util.Locale.ROOT), "PS_PROJECT", project).withDetail(wbs + (cascade ? " and below" : "") + ": " + changed.size() + " element(s) changed" + (reason == null ? "" : "; " + reason)));
        }
        return Data.mapOf("project", project, "wbs", wbs, "action", action, "cascade", cascade, "changed", changed, "skipped", skipped);
    }

    /** Element statuses of a project with their effective values and the history. */
    public Map<String, Object> statuses(Doc prj) {
        List<Object> rows = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(prj.data()))
            rows.add(Data.mapOf("wbs", Data.str(l, "wbs"), "name", Data.str(l, "name"), "parent", Data.str(l, "parent") == null ? "" : Data.str(l, "parent"), "status", statusOf(prj, l), "userStatus", Data.str(l, "userStatus") == null ? "" : Data.str(l, "userStatus"),
                    "responsible", Data.str(l, "responsible") == null ? "" : Data.str(l, "responsible"), "acctAssign", l.get("acctAssign") == null ? Data.bool(l, "leaf") : Data.bool(l, "acctAssign"), "billingElement", Data.bool(l, "billingElement"), "planningElement", l.get("planningElement") == null || Data.bool(l, "planningElement"), "leaf", Data.bool(l, "leaf")));
        return Data.mapOf("project", prj.number(), "projectStatus", prj.status(), "statusControl", statusControl(), "rows", rows, "history", prj.data().get("statusHistory") == null ? new ArrayList<>() : prj.data().get("statusHistory"));
    }
}
