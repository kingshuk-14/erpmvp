package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Governed EBOM-to-MBOM transformation (PLM-002). A transformation starts from a released engineering BOM, lets the manufacturing engineer adapt the component list for a plant, and
 * records every deviation from the EBOM with a reason. It then passes the configured review gates in order (each by a different person, never the preparer, unless configured
 * otherwise). Only then can the manufacturing BOM be created from it, and that BOM cannot be released without the published transformation (see {@code PlmService.release}).
 */
@Service
public class MbomService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public MbomService(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    private Doc ebom(String number) {
        Doc b = number == null ? null : stores.of("plm").find(PlmDocTypes.BOM, number).orElse(null);
        if (b == null) throw new PlatformException.Invalid("Engineering BOM " + number + " does not exist.");
        return b;
    }

    static String hash(Doc bom) {
        StringBuilder sb = new StringBuilder(bom.number() + "|" + Data.str(bom.data(), "version"));
        for (Map<String, Object> l : Data.lines(bom.data())) sb.append('|').append(Data.str(l, "component")).append(':').append(Qty.milli(l.get("qty"))).append(':').append(l.get("scrapBp") == null ? 0 : Data.lng(l, "scrapBp"));
        return DocumentControlService.sha(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private Doc log(Doc d, String event, Principal by, String text) {
        List<Map<String, Object>> h = DocumentControlService.listOf(d, "history");
        h.add(Data.mapOf("event", event, "by", by.username(), "at", clock.instant().toString(), "text", text == null ? "" : text));
        return d.put("history", h);
    }

    /** Normalises the lines and computes the deviations from the EBOM (added, changed, removed components). */
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        Doc e = ebom(Data.str(d.data(), "ebom"));
        if (!"RELEASED".equals(e.status()) && creating) throw new PlatformException.Invalid("Engineering BOM " + e.number() + " is " + e.status() + "; a transformation starts from a released BOM.");
        Map<String, Map<String, Object>> eb = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(e.data())) eb.put(Data.str(l, "component"), l);
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> lines = Data.lines(d.data()), devs = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        int i = 0;
        for (Map<String, Object> l : lines) {
            i++;
            String c = Data.str(l, "component");
            long q = Qty.milli(l.get("qty"));
            if (q <= 0) errors.add("Line " + i + ": the quantity must be positive.");
            if (!seen.add(c)) errors.add("Line " + i + ": component " + c + " appears twice.");
            if (c.equals(Data.str(e.data(), "material"))) errors.add("Line " + i + ": a product cannot be a component of itself.");
            l.put("qtyMilli", q);
            Map<String, Object> src = eb.get(c);
            String type = src == null ? "ADDED" : (Qty.milli(src.get("qty")) != q || (src.get("scrapBp") == null ? 0 : Data.lng(src, "scrapBp")) != (l.get("scrapBp") == null ? 0 : Data.lng(l, "scrapBp")) || !String.valueOf(Data.str(src, "uom")).equals(String.valueOf(Data.str(l, "uom")))) ? "CHANGED" : "SAME";
            l.put("deviation", type);
            if (!"SAME".equals(type)) devs.add(Data.mapOf("component", c, "type", type, "reason", Data.str(l, "reason") == null ? "" : Data.str(l, "reason")));
        }
        List<String> removed = new ArrayList<>();
        if (!lines.isEmpty()) for (String c : eb.keySet()) if (!seen.contains(c)) removed.add(c);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        for (String r : removed) devs.add(Data.mapOf("component", r, "type", "REMOVED", "reason", Data.str(d.data(), "removalNote") == null ? "" : Data.str(d.data(), "removalNote")));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("deviations", devs); m.put("removed", removed); m.put("ebomMaterial", Data.str(e.data(), "material")); m.put("ebomVersion", Data.str(e.data(), "version"));
        if (creating) { m.put("gates", new ArrayList<>()); m.put("history", new ArrayList<>()); }
        return d.withData(m);
    }

    public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        switch (action) {
            case "generate" -> {
                Doc e = ebom(Data.str(d.data(), "ebom"));
                List<Map<String, Object>> lines = new ArrayList<>();
                for (Map<String, Object> l : Data.lines(e.data())) lines.add(Data.mapOf("lineNo", (long) lines.size() + 1, "component", Data.str(l, "component"), "qty", l.get("qty"), "uom", Data.str(l, "uom"), "scrapBp", l.get("scrapBp") == null ? 0L : Data.lng(l, "scrapBp")));
                Doc out = beforeSave(d.put("lines", lines), by, false);
                return log(out, "GENERATE", by, "Copied " + lines.size() + " lines from " + e.number());
            }
            case "submit" -> {
                Doc e = ebom(Data.str(d.data(), "ebom"));
                List<String> errors = new ArrayList<>();
                if (!"RELEASED".equals(e.status())) errors.add("Engineering BOM " + e.number() + " is " + e.status() + "; it must still be released.");
                if (Data.lines(d.data()).isEmpty()) errors.add("The transformation has no lines; generate them from the EBOM first.");
                for (Map<String, Object> dv : DocumentControlService.listOf(d, "deviations"))
                    if (Data.str(dv, "reason") == null || Data.str(dv, "reason").isBlank()) errors.add("Component " + Data.str(dv, "component") + " is " + Data.str(dv, "type") + " against the EBOM: give a reason" + ("REMOVED".equals(Data.str(dv, "type")) ? " in the removal note." : " on the line."));
                if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
                List<Map<String, Object>> gates = new ArrayList<>();
                for (String g : config.stringList(PlmConfigKeys.MBOM_GATES, null)) gates.add(Data.mapOf("gate", g, "status", "PENDING"));
                if (gates.isEmpty()) throw new PlatformException.Invalid("No review gate is configured (" + PlmConfigKeys.MBOM_GATES + "); a transformation without a review is not allowed.");
                return log(d.put("gates", gates).put("ebomHash", hash(e)).put("submittedBy", by.username()), "SUBMIT", by, gates.size() + " review gates");
            }
            case "approve_gate", "reject_gate" -> {
                String gate = Data.str(p, "gate");
                boolean approve = "approve_gate".equals(action);
                List<Map<String, Object>> gates = DocumentControlService.listOf(d, "gates");
                Map<String, Object> g = null;
                for (Map<String, Object> x : gates) {
                    if (gate.equalsIgnoreCase(Data.str(x, "gate"))) { g = x; break; }
                    if (!"APPROVED".equals(Data.str(x, "status"))) throw new PlatformException.Invalid("Gate " + Data.str(x, "gate") + " comes before " + gate + " and is not approved yet.");
                }
                if (g == null) throw new PlatformException.Invalid("There is no review gate '" + gate + "'.");
                if (!"PENDING".equals(Data.str(g, "status"))) throw new PlatformException.Conflict("Gate " + gate + " is already " + Data.str(g, "status") + ".");
                if (config.bool(PlmConfigKeys.MBOM_SEPARATE_REVIEWERS, null)) {
                    if (by.username().equals(d.createdBy()) || by.username().equals(Data.str(d.data(), "submittedBy"))) throw new PlatformException.Invalid("The person who prepared or submitted the transformation cannot decide a review gate.");
                    for (Map<String, Object> x : gates) if (by.username().equals(Data.str(x, "by"))) throw new PlatformException.Invalid("You already decided gate " + Data.str(x, "gate") + "; each gate needs a different reviewer.");
                }
                if (!approve && (Data.str(p, "comment") == null)) throw new PlatformException.Invalid("A rejection needs a comment.");
                g.put("status", approve ? "APPROVED" : "REJECTED"); g.put("by", by.username()); g.put("at", clock.instant().toString()); g.put("comment", Data.str(p, "comment") == null ? "" : Data.str(p, "comment"));
                Doc out = d.put("gates", gates);
                if (!approve) out = out.put("lastRejection", Data.mapOf("gate", gate, "by", by.username(), "comment", Data.str(p, "comment"))).put("gates", new ArrayList<>());
                return log(out, approve ? "GATE_APPROVED" : "GATE_REJECTED", by, gate);
            }
            case "publish" -> {
                List<String> errors = new ArrayList<>();
                for (Map<String, Object> g : DocumentControlService.listOf(d, "gates")) if (!"APPROVED".equals(Data.str(g, "status"))) errors.add("Gate " + Data.str(g, "gate") + " is " + Data.str(g, "status") + ".");
                if (DocumentControlService.listOf(d, "gates").isEmpty()) errors.add("The transformation has not been submitted for review.");
                Doc e = ebom(Data.str(d.data(), "ebom"));
                if (!"RELEASED".equals(e.status()) || !hash(e).equals(Data.str(d.data(), "ebomHash"))) errors.add("The engineering BOM changed after the transformation was submitted; start a new transformation.");
                Doc m = stores.of("plm").find(PlmDocTypes.BOM, Data.str(p, "mbom")).orElse(null);
                if (m == null) errors.add("BOM " + Data.str(p, "mbom") + " does not exist.");
                else {
                    if (!d.number().equals(Data.str(m.data(), "transformation"))) errors.add("BOM " + m.number() + " was not created from this transformation.");
                    Map<String, Long> a = new LinkedHashMap<>(), b = new LinkedHashMap<>();
                    for (Map<String, Object> l : Data.lines(d.data())) a.put(Data.str(l, "component"), Qty.milli(l.get("qty")));
                    for (Map<String, Object> l : Data.lines(m.data())) b.put(Data.str(l, "component"), Qty.milli(l.get("qty")));
                    if (!a.equals(b)) errors.add("The components of BOM " + m.number() + " differ from the approved transformation.");
                }
                if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
                return log(d.put("mbom", m.number()).put("publishedAt", clock.instant().toString()), "PUBLISH", by, "Manufacturing BOM " + m.number());
            }
            default -> { return d; }
        }
    }
}
