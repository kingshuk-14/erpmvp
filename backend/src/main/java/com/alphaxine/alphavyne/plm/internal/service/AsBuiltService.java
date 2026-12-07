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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * As-built records (PLM-007): what was really built for a serial number or batch, compared with the as-designed BOM; deviations need a recorded disposition before the record is
 * sealed. A sealed record carries a SHA-256 seal over its content, cannot be edited, and is corrected only by superseding it with a new record. The sealed records of a product
 * form its digital product record (see {@link PlmTraceFlows}).
 */
@Service
public class AsBuiltService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public AsBuiltService(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    private Doc log(Doc d, String event, Principal by, String text) {
        List<Map<String, Object>> h = DocumentControlService.listOf(d, "history");
        h.add(Data.mapOf("event", event, "by", by.username(), "at", clock.instant().toString(), "text", text == null ? "" : text));
        return d.put("history", h);
    }

    /** Normalises lines and recomputes the deviations against the as-designed BOM, keeping dispositions already recorded for the same component. */
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        String serial = Data.str(d.data(), "serial"), batch = Data.str(d.data(), "batch");
        if (serial == null && batch == null) throw new PlatformException.Invalid("Give a serial number or a batch: an as-built record belongs to one of them.");
        if (serial != null && batch != null) throw new PlatformException.Invalid("A record is for a serial number or for a batch, not both.");
        long units = Qty.milli(d.data().get("qty"));
        if (units <= 0) throw new PlatformException.Invalid("The quantity covered by the record must be positive.");
        if (serial != null && units != 1000) throw new PlatformException.Invalid("A serial-number record covers exactly one unit.");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> lines = Data.lines(d.data());
        for (Map<String, Object> l : lines) {
            long q = Qty.milli(l.get("qty"));
            if (q <= 0) throw new PlatformException.Invalid("Component " + Data.str(l, "component") + ": the quantity must be positive.");
            l.put("qtyMilli", q);
        }
        m.put("lines", lines);
        Map<String, Map<String, Object>> old = new LinkedHashMap<>();
        for (Map<String, Object> o : DocumentControlService.listOf(d, "deviations")) old.put(Data.str(o, "component") + "|" + Data.str(o, "type"), o);
        List<Map<String, Object>> devs = new ArrayList<>();
        String bomNo = Data.str(d.data(), "bom");
        if (bomNo != null) {
            Doc bom = stores.of("plm").find(PlmDocTypes.BOM, bomNo).orElseThrow(() -> new PlatformException.Invalid("BOM " + bomNo + " does not exist."));
            if (!Data.str(bom.data(), "material").equals(Data.str(d.data(), "material"))) throw new PlatformException.Invalid("BOM " + bomNo + " is for " + Data.str(bom.data(), "material") + ", not for this product.");
            long base = Data.lng(bom.data(), "baseQtyMilli") == 0 ? 1000 : Data.lng(bom.data(), "baseQtyMilli");
            Map<String, Long> actual = new LinkedHashMap<>();
            for (Map<String, Object> l : lines) actual.merge(Data.str(l, "component"), Data.lng(l, "qtyMilli"), Long::sum);
            Set<String> designed = new LinkedHashSet<>();
            for (Map<String, Object> l : Data.lines(bom.data())) {
                String c = Data.str(l, "component");
                designed.add(c);
                long need = Math.round((double) (Qty.milli(l.get("qty")) * units) / base), allow = need + Math.round(need * (l.get("scrapBp") == null ? 0 : Data.lng(l, "scrapBp")) / 10000.0);
                long got = actual.getOrDefault(c, 0L);
                if (got == 0) devs.add(dev(old, c, "MISSING", need, 0));
                else if (got < need) devs.add(dev(old, c, "SHORT", need, got));
                else if (got > allow) devs.add(dev(old, c, "OVER", need, got));
            }
            for (var e : actual.entrySet()) if (!designed.contains(e.getKey())) devs.add(dev(old, e.getKey(), "EXTRA", 0, e.getValue()));
        }
        m.put("deviations", devs);
        if (creating) { m.put("attachments", new ArrayList<>()); m.put("history", new ArrayList<>()); }
        return d.withData(m);
    }

    private static Map<String, Object> dev(Map<String, Map<String, Object>> old, String c, String type, long designMilli, long actualMilli) {
        Map<String, Object> o = old.get(c + "|" + type);
        return Data.mapOf("component", c, "type", type, "designQtyMilli", designMilli, "actualQtyMilli", actualMilli, "disposition", o == null ? "" : Data.str(o, "disposition") == null ? "" : Data.str(o, "disposition"),
                "reason", o == null || Data.str(o, "reason") == null ? "" : Data.str(o, "reason"), "by", o == null || Data.str(o, "by") == null ? "" : Data.str(o, "by"));
    }

    static String seal(Doc d) {
        StringBuilder sb = new StringBuilder(d.number()).append('|').append(Data.str(d.data(), "material")).append('|').append(Data.str(d.data(), "serial")).append('|').append(Data.str(d.data(), "batch")).append('|').append(Data.str(d.data(), "qty"))
                .append('|').append(Data.str(d.data(), "productionOrder")).append('|').append(Data.str(d.data(), "bom"));
        for (Map<String, Object> l : Data.lines(d.data())) sb.append("|L").append(Data.str(l, "component")).append(':').append(Data.lng(l, "qtyMilli")).append(':').append(Data.str(l, "batch")).append(':').append(Data.str(l, "serial")).append(':').append(Data.str(l, "supplierLot"));
        for (Map<String, Object> a : DocumentControlService.listOf(d, "attachments")) sb.append("|A").append(Data.str(a, "module")).append('/').append(Data.str(a, "kind")).append('/').append(Data.str(a, "number"));
        for (Map<String, Object> v : DocumentControlService.listOf(d, "deviations")) sb.append("|D").append(Data.str(v, "component")).append(':').append(Data.str(v, "type")).append(':').append(Data.str(v, "disposition"));
        return DocumentControlService.sha(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    public Map<String, Object> verify(Doc d) {
        Map<String, Object> s = d.data().get("seal") instanceof Map<?, ?> mm ? castMap(mm) : null;
        if (s == null) return Data.mapOf("record", d.number(), "sealed", false, "valid", false, "reason", "not sealed");
        boolean ok = seal(d).equals(Data.str(s, "hash"));
        return Data.mapOf("record", d.number(), "sealed", true, "valid", ok, "reason", ok ? "" : "content changed after sealing", "sealedBy", Data.str(s, "by"), "sealedAt", Data.str(s, "at"));
    }

    @SuppressWarnings("unchecked") private static Map<String, Object> castMap(Map<?, ?> m) { return (Map<String, Object>) m; }

    public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        switch (action) {
            case "attach" -> {
                String module = Data.str(p, "module"), kind = Data.str(p, "kind"), number = Data.str(p, "number");
                Doc t;
                try { t = stores.of(module).find(kind, number).orElse(null); } catch (RuntimeException e) { throw new PlatformException.Invalid("Module " + module + " is not available here."); }
                if (t == null) throw new PlatformException.Invalid(module + " " + kind + " " + number + " does not exist.");
                List<Map<String, Object>> at = DocumentControlService.listOf(d, "attachments");
                if (at.stream().anyMatch(a -> module.equals(Data.str(a, "module")) && kind.equals(Data.str(a, "kind")) && number.equals(Data.str(a, "number")))) throw new PlatformException.Conflict("That document is already attached.");
                at.add(Data.mapOf("module", module, "kind", kind, "number", number, "note", Data.str(p, "note") == null ? "" : Data.str(p, "note"), "by", by.username(), "at", clock.instant().toString()));
                return log(d.put("attachments", at), "ATTACH", by, module + " " + kind + " " + number);
            }
            case "dispose" -> {
                String c = Data.str(p, "component");
                List<Map<String, Object>> devs = DocumentControlService.listOf(d, "deviations");
                Map<String, Object> v = devs.stream().filter(x -> c.equals(Data.str(x, "component"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("Component " + c + " has no deviation to dispose of."));
                v.put("disposition", Data.str(p, "disposition")); v.put("reason", Data.str(p, "reason")); v.put("by", by.username());
                return log(d.put("deviations", devs), "DISPOSE", by, c + " " + Data.str(p, "disposition"));
            }
            case "seal" -> {
                List<String> errors = new ArrayList<>();
                if (Data.lines(d.data()).isEmpty()) errors.add("The record has no components.");
                if (config.bool(PlmConfigKeys.ASBUILT_BLOCK_DEVIATIONS, null))
                    for (Map<String, Object> v : DocumentControlService.listOf(d, "deviations")) if (Data.str(v, "disposition") == null || Data.str(v, "disposition").isBlank()) errors.add("Deviation " + Data.str(v, "type") + " of " + Data.str(v, "component") + " has no disposition.");
                if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
                Doc out = log(d, "SEAL", by, "");
                return out.put("seal", Data.mapOf("hash", seal(out), "by", by.username(), "at", clock.instant().toString()));
            }
            case "supersede" -> {
                String rep = Data.str(p, "replacement");
                Doc r = stores.of("plm").find(PlmDocTypes.ASBUILT, rep).orElseThrow(() -> new PlatformException.Invalid("Replacement " + rep + " does not exist."));
                if (r.number().equals(d.number())) throw new PlatformException.Invalid("A record cannot supersede itself.");
                if (!Data.str(r.data(), "material").equals(Data.str(d.data(), "material"))) throw new PlatformException.Invalid("The replacement is for another product.");
                return log(d.put("supersededBy", r.number()).put("supersededReason", Data.str(p, "reason")), "SUPERSEDE", by, rep);
            }
            default -> { return d; }
        }
    }
}
