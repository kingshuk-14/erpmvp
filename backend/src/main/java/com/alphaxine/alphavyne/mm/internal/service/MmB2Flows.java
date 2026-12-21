package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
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

/** MM-028: source determination for approved requisitions and their collective conversion into draft orders grouped by vendor, plant and company. */
@Service
public class MmB2Flows {
    private final DocEngine engine;
    private final MmB2Rules rules;
    private final Clock clock;

    public MmB2Flows(DocEngine engine, MmB2Rules rules, Clock clock) { this.engine = engine; this.rules = rules; this.clock = clock; }

    /**
     * Converts every approved requisition (of the plant, if given) whose lines all have a source into draft purchase orders: one per vendor, plant and company, lines of several requisitions
     * merged. Requisitions with a line that has no source or no price stay approved and are reported with the reason. Quota shares are honoured within the run.
     */
    @Transactional
    public Map<String, Object> convertApproved(String plant, Principal by) {
        LocalDate today = LocalDate.now(clock);
        List<Doc> prs = engine.list("mm", MmDocTypes.PR, RecordStore.Query.of(MmDocTypes.PR).status("APPROVED").limit(500), by).stream().filter(p -> plant == null || plant.isBlank() || plant.equals(Data.str(p.data(), "plant"))).toList();
        Map<String, Long> ordered = new LinkedHashMap<>();
        Map<String, List<Map<String, Object>>> byKey = new LinkedHashMap<>();
        Map<String, Doc> header = new LinkedHashMap<>();
        Map<String, List<String>> prOfKey = new LinkedHashMap<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        List<String> converted = new ArrayList<>();
        for (Doc pr : prs) {
            List<Map<String, Object>> picked = new ArrayList<>();
            List<String> keys = new ArrayList<>();
            String why = null;
            Map<String, Long> tmp = new LinkedHashMap<>(ordered);
            for (Map<String, Object> l : Data.lines(pr.data())) {
                var src = rules.determine(pr.companyCode(), Data.str(l, "material"), Data.str(pr.data(), "plant"), today, tmp);
                if (src.isEmpty()) { why = "line " + Data.lng(l, "lineNo") + ": no source (source list or price condition) for " + Data.str(l, "material"); break; }
                long price = src.get().unitPrice() > 0 ? src.get().unitPrice() : l.get("estimatedPrice") == null ? 0 : Data.lng(l, "estimatedPrice");
                if (price <= 0) { why = "line " + Data.lng(l, "lineNo") + ": no price for " + Data.str(l, "material"); break; }
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("material", l.get("material")); o.put("qty", l.get("qty")); o.put("uom", l.get("uom")); o.put("unitPrice", price);
                if (l.get("requiredDate") != null) o.put("deliveryDate", l.get("requiredDate"));
                for (String k : List.of("costObjectType", "costObject", "wbs", "internalOrder")) if (l.get(k) != null) o.put(k, l.get(k));   // wave W1: the cost object follows the line into the order
                o.put("_vendor", src.get().vendor());
                picked.add(o);
                tmp.merge(src.get().vendor(), com.alphaxine.alphavyne.platform.common.records.Qty.milli(l, "qty"), Long::sum);
            }
            if (why != null) { skipped.add(Data.mapOf("requisition", pr.number(), "reason", why)); continue; }
            ordered.clear(); ordered.putAll(tmp);
            for (Map<String, Object> o : picked) {
                String key = o.remove("_vendor") + "|" + Data.str(pr.data(), "plant") + "|" + pr.companyCode();
                byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(o);
                header.putIfAbsent(key, pr);
                prOfKey.computeIfAbsent(key, k -> new ArrayList<>()).add(pr.number());
                keys.add(key);
            }
            converted.add(pr.number());
        }
        List<Map<String, Object>> orders = new ArrayList<>();
        Map<String, String> poOfPr = new LinkedHashMap<>();
        for (var e : byKey.entrySet()) {
            Doc pr = header.get(e.getKey());
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", pr.companyCode()); h.put("plant", Data.str(pr.data(), "plant")); h.put("vendor", e.getKey().split("\\|")[0]); h.put("docDate", today.toString()); h.put("currency", pr.currency());
            if (Data.str(pr.data(), "purchasingGroup") != null) h.put("purchasingGroup", Data.str(pr.data(), "purchasingGroup"));
            h.put("note", "Collective order from requisitions " + String.join(", ", prOfKey.get(e.getKey()).stream().distinct().toList()));
            Doc po = engine.create("mm", MmDocTypes.PO, h, e.getValue(), by);
            orders.add(Data.mapOf("order", po.number(), "vendor", h.get("vendor"), "plant", h.get("plant"), "lines", e.getValue().size(), "requisitions", prOfKey.get(e.getKey()).stream().distinct().toList()));
            for (String n : prOfKey.get(e.getKey())) poOfPr.putIfAbsent(n, po.number());
        }
        for (String n : converted) {
            Doc pr = engine.get("mm", MmDocTypes.PR, n, by);
            engine.transition("mm", MmDocTypes.PR, n, "convert", Map.of("po", poOfPr.get(n)), by);
            for (var e : byKey.entrySet()) if (prOfKey.get(e.getKey()).contains(n)) engine.follow(pr, "MM_PO", orders.stream().filter(o -> o.get("vendor").equals(e.getKey().split("\\|")[0]) && o.get("plant").equals(e.getKey().split("\\|")[1])).map(o -> (String) o.get("order")).findFirst().orElse(poOfPr.get(n)), pr.companyCode(), by.username());
        }
        if (prs.isEmpty()) throw new PlatformException.Conflict("There is no approved requisition to convert.");
        return Data.mapOf("orders", orders, "converted", converted, "skipped", skipped);
    }
}
